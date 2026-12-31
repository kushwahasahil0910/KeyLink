package com.keylink.receiver.network

import com.keylink.core.ControllerSlot
import com.keylink.core.IDLE_TIMEOUT_MS
import com.keylink.core.InputSink
import com.keylink.core.PairingWindow
import com.keylink.core.ServerSession
import com.keylink.core.TokenStore
import org.java_websocket.WebSocket
import org.java_websocket.drafts.Draft_6455
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.protocols.Protocol
import org.java_websocket.server.DefaultSSLWebSocketServerFactory
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** WebSocket plumbing only; authentication and validation live in [ServerSession]. */
class SocketServer(
    port: Int,
    private val identity: Identity,
    private val name: String,
    private val pairing: PairingWindow,
    private val tokens: TokenStore,
    private val sink: InputSink,
    private val onPeer: (String?) -> Unit,
    private val onFailure: (String) -> Unit,
) : WebSocketServer(InetSocketAddress(port), listOf(Draft_6455(emptyList(), listOf(Protocol("")), 1024))) {
    private val slot = ControllerSlot()
    private val sessions = ConcurrentHashMap<WebSocket, ServerSession>()
    private val reaper = Executors.newSingleThreadScheduledExecutor()

    init {
        isReuseAddr = true
        setWebSocketFactory(DefaultSSLWebSocketServerFactory(identity.sslContext()))
    }

    override fun onStart() {
        reaper.scheduleAtFixedRate({
            val now = System.currentTimeMillis()
            sessions.forEach { (socket, session) ->
                if (now - session.lastSeen > IDLE_TIMEOUT_MS) { drop(socket); socket.close() }
            }
        }, 2, 2, TimeUnit.SECONDS)
    }

    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        if (sessions.size >= 8) return conn.close()
        val session = ServerSession(
            identity.fingerprint, name, "android", pairing, tokens, slot, sink,
            send = { if (conn.isOpen) conn.send(it) }, close = { conn.close() },
        )
        sessions[conn] = session
        session.start()
    }

    override fun onMessage(conn: WebSocket, message: String) {
        val session = sessions[conn] ?: return
        val before = session.authenticated
        session.receive(message)
        if (!before && session.authenticated) onPeer(session.peerName)
    }

    override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) = drop(conn)

    override fun onError(conn: WebSocket?, ex: Exception) {
        if (conn == null) onFailure(ex.message ?: "Server error") else drop(conn)
    }

    private fun drop(conn: WebSocket) {
        val session = sessions.remove(conn) ?: return
        session.closed()
        if (session.authenticated) onPeer(null)
    }

    fun warn(message: String) = sessions.forEach { (socket, session) ->
        if (session.authenticated && socket.isOpen) {
            socket.send(com.keylink.core.Json.write(mapOf("t" to "warn", "msg" to message)))
        }
    }

    fun disconnectAll() = sessions.keys.toList().forEach { drop(it); it.close() }

    fun shutdown() {
        reaper.shutdownNow()
        disconnectAll()
        runCatching { stop(500) }
    }
}
