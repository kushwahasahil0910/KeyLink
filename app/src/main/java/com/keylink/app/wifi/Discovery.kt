package com.keylink.app.wifi

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.keylink.core.PairingLink
import com.keylink.core.SERVICE_TYPE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FoundReceiver(val service: String, val host: String, val port: Int)

/** mDNS browse. NsdManager resolves one service at a time, so results are queued. */
@Suppress("DEPRECATION")
class Discovery(context: Context) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val found = MutableStateFlow<List<FoundReceiver>>(emptyList())
    val receivers = found.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    fun start() {
        if (listener != null) return
        found.value = emptyList()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { main.post { if (listener === this) listener = null } }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { queue.add(info); resolveNext() } }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { found.value = found.value.filter { it.service != info.serviceName } }
            }
        }
        listener = l
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
    }

    private fun resolveNext() {
        if (resolving || listener == null) return
        val next = queue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) { main.post { resolving = false; resolveNext() } }
            override fun onServiceResolved(info: NsdServiceInfo) {
                main.post {
                    val host = info.host?.hostAddress
                    if (host != null && PairingLink.isLocalAddress(host)) {
                        found.value = found.value.filter { it.service != info.serviceName } +
                            FoundReceiver(info.serviceName, host, info.port)
                    }
                    resolving = false
                    resolveNext()
                }
            }
        })
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        queue.clear()
    }
}
