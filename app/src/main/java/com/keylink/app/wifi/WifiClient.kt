package com.keylink.app.wifi

import android.annotation.SuppressLint
import android.os.SystemClock
import com.keylink.core.ClientHandshake
import com.keylink.core.Credential
import com.keylink.core.Crypto
import com.keylink.core.IDLE_TIMEOUT_MS
import com.keylink.core.InputEvent
import com.keylink.core.Json
import com.keylink.core.PING_INTERVAL_MS
import com.keylink.core.Protocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.Proxy
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** One connection attempt to one receiver address. Create a new instance to reconnect. */
class WifiClient(
    private val scope: CoroutineScope,
    private val host: String,
    private val port: Int,
    /** Null only while pairing by typed code; the handshake then proves the certificate. */
    private val pinned: String?,
    private val credential: Credential,
    private val deviceName: String,
    private val listener: Listener,
) {
    interface Listener {
        fun onReady(client: WifiClient, serverName: String, platform: String, fingerprint: String, newToken: String?)
        fun onNotice(client: WifiClient, message: String)
        /** code is "network" for transport failures, otherwise the receiver's error code. */
        fun onClosed(client: WifiClient, code: String, message: String)
    }

    private var socket: WebSocket? = null
    private var handshake: ClientHandshake? = null
    private var fingerprint = ""
    @Volatile private var ready = false
    @Volatile private var finished = false
    @Volatile private var lastPong = 0L
    private var heartbeat: Job? = null

    @SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
    private val trust = object : X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(chain: Array<X509Certificate>, type: String) {
            throw CertificateException()
        }
        override fun checkServerTrusted(chain: Array<X509Certificate>, type: String) {
            if (chain.isEmpty()) throw CertificateException("No certificate")
            if (pinned != null && Crypto.sha256(chain[0].encoded) != pinned) {
                throw CertificateException("Receiver certificate changed")
            }
        }
    }

    private val http = OkHttpClient.Builder()
        .sslSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }.socketFactory, trust)
        .hostnameVerifier { _, _ -> true } // identity comes from the pinned fingerprint, not the IP
        .proxy(Proxy.NO_PROXY)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    fun open() {
        require(pinned != null || credential is Credential.Code) { "A token is only sent to a pinned receiver" }
        socket = http.newWebSocket(Request.Builder().url("https://$host:$port/").build(), events)
        heartbeat = scope.launch {
            delay(IDLE_TIMEOUT_MS) // cancelled once the handshake succeeds
            if (!ready) finish("network", "The receiver did not answer")
        }
    }

    private val events = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            val certificate = response.handshake?.peerCertificates?.firstOrNull() as? X509Certificate
                ?: return finish("network", "The connection is not encrypted")
            fingerprint = Crypto.sha256(certificate.encoded)
            handshake = ClientHandshake(credential, fingerprint, deviceName)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (finished) return
            if (ready) {
                val m = Json.read(text) ?: return
                when (m["t"]) {
                    "pong" -> lastPong = SystemClock.elapsedRealtime()
                    "warn" -> listener.onNotice(this@WifiClient, m["msg"] as? String ?: return)
                    "err" -> finish(m["code"] as? String ?: "bad", m["msg"] as? String ?: "Disconnected")
                }
                return
            }
            when (val step = handshake?.receive(text) ?: return) {
                is ClientHandshake.Step.Send -> webSocket.send(step.text)
                is ClientHandshake.Step.Ready -> {
                    lastPong = SystemClock.elapsedRealtime()
                    ready = true
                    listener.onReady(this@WifiClient, step.serverName, step.platform, fingerprint, step.newToken)
                    heartbeat?.cancel()
                    heartbeat = scope.launch {
                        while (!finished) {
                            webSocket.send("""{"t":"ping"}""")
                            delay(PING_INTERVAL_MS)
                            if (SystemClock.elapsedRealtime() - lastPong > IDLE_TIMEOUT_MS) finish("network", "Connection lost")
                        }
                    }
                }
                is ClientHandshake.Step.Fail -> finish(step.code, step.message)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) =
            finish("network", "The receiver closed the connection")

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            finish("network", "Cannot reach $host:$port (${t.message ?: t.javaClass.simpleName})")
    }

    fun send(event: InputEvent): Boolean = ready && socket?.send(Protocol.encode(event)) == true

    fun close() {
        if (ready) send(InputEvent.ReleaseAll)
        finished = true
        ready = false
        heartbeat?.cancel()
        socket?.close(1000, null)
    }

    @Synchronized private fun finish(code: String, message: String) {
        if (finished) return
        finished = true
        ready = false
        heartbeat?.cancel()
        socket?.cancel()
        listener.onClosed(this, code, message)
    }
}
