package com.keylink.receiver.network

import android.content.Context
import android.os.Build
import com.keylink.core.DEFAULT_PORT
import com.keylink.core.InputSink
import com.keylink.core.PairingLink
import com.keylink.core.PairingWindow
import com.keylink.core.TokenStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface

data class ReceiverStatus(
    val running: Boolean = false,
    val peer: String? = null,
    val pairingCode: String? = null,
    val error: String? = null,
)

/** Shared by the settings screen and the accessibility service. */
class ReceiverHub private constructor(private val context: Context) : TokenStore {
    private val prefs = context.getSharedPreferences("receiver", Context.MODE_PRIVATE)
    private val mutableStatus = MutableStateFlow(ReceiverStatus())
    val status = mutableStatus.asStateFlow()
    val pairing = PairingWindow()
    private val identity by lazy { Identity(context) }
    private var server: SocketServer? = null
    private var advertiser: Advertiser? = null

    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(value) = prefs.edit().putBoolean("enabled", value).apply()

    val pairedNames: List<String>
        get() = prefs.all.filterKeys { it.startsWith(TOKEN) }.values.map { it.toString() }

    override fun add(tokenHash: String, deviceName: String) {
        prefs.edit().putString(TOKEN + tokenHash, deviceName).apply()
        mutableStatus.update { it.copy(pairingCode = null) }
    }

    override fun contains(tokenHash: String) = prefs.contains(TOKEN + tokenHash)

    fun forgetAll() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(TOKEN) }.forEach(editor::remove)
        editor.apply()
        server?.disconnectAll()
    }

    @Synchronized fun start(sink: InputSink, onPeer: (String?) -> Unit) {
        if (server != null) return
        try {
            server = SocketServer(
                DEFAULT_PORT, identity, Build.MODEL, pairing, this, sink,
                onPeer = { peer ->
                    mutableStatus.update { it.copy(peer = peer) }
                    onPeer(peer)
                },
                onFailure = { message -> mutableStatus.update { it.copy(running = false, error = message) } },
            ).also { it.start() }
            advertiser = Advertiser(context).also { it.start(Build.MODEL, DEFAULT_PORT) }
            mutableStatus.value = ReceiverStatus(running = true)
        } catch (e: Exception) {
            mutableStatus.value = ReceiverStatus(error = "Could not start the receiver: ${e.message}")
        }
    }

    @Synchronized fun stop() {
        server?.shutdown(); server = null
        advertiser?.stop(); advertiser = null
        pairing.consume()
        mutableStatus.value = ReceiverStatus()
    }

    fun disconnect() = server?.disconnectAll()
    fun warn(message: String) = server?.warn(message)

    fun openPairing() {
        val code = pairing.open()
        mutableStatus.update { it.copy(pairingCode = code) }
    }

    fun pairingLink(code: String): PairingLink? {
        val hosts = localAddresses()
        if (hosts.isEmpty()) return null
        return PairingLink(hosts, DEFAULT_PORT, identity.fingerprint, code, Build.MODEL)
    }

    fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }.filter(PairingLink::isLocalAddress)
    }.getOrDefault(emptyList())

    companion object {
        private const val TOKEN = "token:"
        @Volatile private var instance: ReceiverHub? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: ReceiverHub(context.applicationContext).also { instance = it }
        }
    }
}
