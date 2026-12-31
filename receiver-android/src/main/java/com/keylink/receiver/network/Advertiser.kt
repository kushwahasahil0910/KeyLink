package com.keylink.receiver.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.keylink.core.SERVICE_TYPE

class Advertiser(context: Context) : NsdManager.RegistrationListener {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private var registered = false

    fun start(name: String, port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = name
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, this)
        registered = true
    }

    fun stop() {
        if (registered) runCatching { nsd.unregisterService(this) }
        registered = false
    }

    override fun onServiceRegistered(info: NsdServiceInfo) {}
    override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) { registered = false }
    override fun onServiceUnregistered(info: NsdServiceInfo) {}
    override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
}
