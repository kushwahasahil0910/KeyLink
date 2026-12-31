package com.keylink.core

/** What the controller remembers or was told about a receiver. */
sealed interface Credential {
    data class Code(val code: String) : Credential
    data class Token(val token: String) : Credential
}

/**
 * Controller side of the handshake. The transport must already have verified the certificate
 * against a pinned fingerprint whenever one is known.
 */
class ClientHandshake(
    private val credential: Credential,
    private val fingerprint: String,
    private val deviceName: String,
) {
    sealed interface Step {
        data class Send(val text: String) : Step
        data class Ready(val serverName: String, val platform: String, val newToken: String?) : Step
        data class Fail(val code: String, val message: String) : Step
    }

    private var serverName = ""
    private var platform = ""
    private var key: ByteArray? = null
    private val nonce = Crypto.randomHex(16)
    private var sent = false

    fun receive(text: String): Step {
        val m = Json.read(text) ?: return Step.Fail("bad", "Unreadable reply from receiver")
        return when (m["t"]) {
            "hello" -> hello(m)
            "paired" -> {
                val k = key
                val token = m["token"] as? String
                val proof = m["proof"] as? String
                if (k == null || token.isNullOrEmpty() || proof == null ||
                    !Crypto.equal(proof, Crypto.proof(k, "server", fingerprint, nonce))
                ) Step.Fail("auth", "The receiver could not prove it knows the pairing code")
                else Step.Ready(serverName, platform, token)
            }
            "ok" ->
                if (sent && credential is Credential.Token) Step.Ready(serverName, platform, null)
                else Step.Fail("bad", "Unexpected reply from receiver")
            "err" -> Step.Fail(m["code"] as? String ?: "bad", m["msg"] as? String ?: "Receiver refused the connection")
            else -> Step.Fail("bad", "Unexpected reply from receiver")
        }
    }

    private fun hello(m: Map<String, Any>): Step {
        if (sent || m["v"] != PROTOCOL_VERSION.toLong()) return Step.Fail("version", "Receiver version is not compatible")
        val serverNonce = m["nonce"] as? String ?: return Step.Fail("bad", "Receiver sent no nonce")
        if (serverNonce.length != 32 || serverNonce.any { it !in "0123456789abcdef" }) return Step.Fail("bad", "Invalid nonce")
        serverName = m["name"] as? String ?: "Receiver"
        platform = m["platform"] as? String ?: "unknown"
        sent = true
        return Step.Send(
            when (credential) {
                is Credential.Token -> Json.write(mapOf("t" to "auth", "token" to credential.token, "name" to deviceName))
                is Credential.Code -> {
                    val k = Crypto.pairingKey(credential.code, serverNonce).also { key = it }
                    Json.write(
                        mapOf(
                            "t" to "pair", "nonce" to nonce, "name" to deviceName,
                            "proof" to Crypto.proof(k, "client", fingerprint, nonce),
                        )
                    )
                }
            }
        )
    }
}

/** A short-lived, single-use pairing code. */
class PairingWindow(private val clock: () -> Long = System::currentTimeMillis) {
    private var code: String? = null
    private var expires = 0L
    private var failures = 0

    @Synchronized fun open(lifetimeMs: Long = 300_000): String {
        failures = 0
        expires = clock() + lifetimeMs
        return Crypto.newCode().also { code = it }
    }
    @Synchronized fun current(): String? = code?.takeIf { clock() < expires }
    @Synchronized fun failed() { if (++failures >= 5) code = null }
    @Synchronized fun consume() { code = null }
}

interface TokenStore {
    fun add(tokenHash: String, deviceName: String)
    fun contains(tokenHash: String): Boolean
}

/** Makes sure only one controller drives the receiver at a time. */
class ControllerSlot {
    private var owner: Any? = null
    @Synchronized fun take(who: Any): Boolean = if (owner == null || owner === who) { owner = who; true } else false
    @Synchronized fun release(who: Any) { if (owner === who) owner = null }
}

/** Receiver side of one connection. Nothing reaches [sink] until the peer has authenticated. */
class ServerSession(
    private val fingerprint: String,
    private val serverName: String,
    private val platform: String,
    private val pairing: PairingWindow,
    private val tokens: TokenStore,
    private val slot: ControllerSlot,
    private val sink: InputSink,
    private val send: (String) -> Unit,
    private val close: () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val nonce = Crypto.randomHex(16)
    var authenticated = false
        private set
    var peerName = ""
        private set
    @Volatile var lastSeen = clock()
        private set
    private var windowStart = 0L
    private var count = 0
    private var closed = false

    fun start() = send(Json.write(mapOf("t" to "hello", "v" to PROTOCOL_VERSION, "nonce" to nonce, "name" to serverName, "platform" to platform)))

    @Synchronized fun receive(text: String) {
        if (closed) return
        val now = clock()
        lastSeen = now
        if (now - windowStart >= 1000) { windowStart = now; count = 0 }
        if (++count > 1000) return refuse("rate", "Too many messages")
        if (text.length > MAX_MESSAGE) return refuse("bad", "Message too large")
        val m = Json.read(text) ?: return refuse("bad", "Invalid message")
        if (!authenticated) return authenticate(m)
        if (m["t"] == "ping") return send("""{"t":"pong"}""")
        val event = Protocol.decode(m) ?: return refuse("bad", "Invalid command")
        sink.send(event)
    }

    private fun authenticate(m: Map<String, Any>) {
        val name = (m["name"] as? String ?: "Controller").take(40)
        when (m["t"]) {
            "auth" -> {
                val token = m["token"] as? String ?: return refuse("auth", "Pair again")
                if (!tokens.contains(Crypto.sha256(token.toByteArray()))) return refuse("auth", "This phone is not paired. Pair again.")
                if (!slot.take(this)) return refuse("busy", "Another controller is connected")
                accept(name, """{"t":"ok"}""")
            }
            "pair" -> {
                val code = pairing.current() ?: return refuse("expired", "Open a new pairing code on the receiver")
                val clientNonce = m["nonce"] as? String ?: return refuse("bad", "Invalid pairing request")
                val proof = m["proof"] as? String ?: return refuse("bad", "Invalid pairing request")
                val key = Crypto.pairingKey(code, nonce)
                if (!Crypto.equal(proof, Crypto.proof(key, "client", fingerprint, clientNonce))) {
                    pairing.failed()
                    return refuse("auth", "Wrong pairing code")
                }
                if (!slot.take(this)) return refuse("busy", "Another controller is connected")
                pairing.consume()
                val token = Crypto.randomHex(32)
                tokens.add(Crypto.sha256(token.toByteArray()), name)
                accept(name, Json.write(mapOf("t" to "paired", "token" to token, "proof" to Crypto.proof(key, "server", fingerprint, clientNonce))))
            }
            else -> refuse("auth", "Authentication required")
        }
    }

    private fun accept(name: String, reply: String) {
        authenticated = true
        peerName = name
        send(reply)
    }

    private fun refuse(code: String, message: String) {
        send(Json.write(mapOf("t" to "err", "code" to code, "msg" to message)))
        closed()
        close()
    }

    /** Safe to call more than once. Releases anything the controller was holding. */
    @Synchronized fun closed() {
        if (closed) return
        closed = true
        if (authenticated) sink.send(InputEvent.ReleaseAll)
        slot.release(this)
    }
}

data class PairingLink(val hosts: List<String>, val port: Int, val fingerprint: String, val code: String, val name: String) {
    fun encode() = "keylink://pair?h=${hosts.joinToString(",")}&p=$port&fp=$fingerprint&c=$code&n=" +
        java.net.URLEncoder.encode(name, "UTF-8")

    companion object {
        fun parse(text: String): PairingLink? {
            if (!text.startsWith("keylink://pair?") || text.length > 600) return null
            val q = text.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val hosts = q["h"]?.split(',')?.filter { isLocalAddress(it) } ?: return null
            val port = q["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val fp = q["fp"]?.takeIf { it.length == 64 && it.all { c -> c in "0123456789abcdef" } } ?: return null
            val code = q["c"]?.takeIf { Crypto.normalizeCode(it).length == 8 } ?: return null
            if (hosts.isEmpty()) return null
            val name = try { java.net.URLDecoder.decode(q["n"].orEmpty(), "UTF-8") } catch (e: IllegalArgumentException) { "" }
            return PairingLink(hosts, port, fp, code, name.ifBlank { hosts.first() })
        }

        /** KeyLink only connects to private, link-local or CGNAT (VPN) IPv4 addresses. */
        fun isLocalAddress(host: String): Boolean {
            val p = host.split('.').map { it.toIntOrNull() ?: return false }
            if (p.size != 4 || p.any { it !in 0..255 }) return false
            return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) ||
                (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127)
        }
    }
}
