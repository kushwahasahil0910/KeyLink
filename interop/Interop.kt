import com.keylink.core.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** Drives a real receiver with the same handshake and wire code the Android app uses. */
fun main(args: Array<String>) {
    val (port, fingerprint, code) = args
    val trust = object : X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(c: Array<X509Certificate>, a: String) {}
        override fun checkServerTrusted(c: Array<X509Certificate>, a: String) {
            check(Crypto.sha256(c[0].encoded) == fingerprint) { "certificate mismatch" }
        }
    }
    System.setProperty("jdk.internal.httpclient.disableHostnameVerification", "true")
    val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
    val inbox = LinkedBlockingQueue<String>()
    val listener = object : WebSocket.Listener {
        override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            inbox.put(data.toString()); ws.request(1); return null
        }
    }
    val client = HttpClient.newBuilder().sslContext(tls).proxy(HttpClient.Builder.NO_PROXY).build()
    fun next() = inbox.poll(10, TimeUnit.SECONDS) ?: error("receiver did not answer")
    fun open() = client.newWebSocketBuilder().buildAsync(URI("wss://127.0.0.1:$port"), listener).get(10, TimeUnit.SECONDS)
    fun login(credential: Credential): Pair<WebSocket, ClientHandshake.Step.Ready> {
        val ws = open()
        val handshake = ClientHandshake(credential, fingerprint, "Interop")
        val send = handshake.receive(next()) as ClientHandshake.Step.Send
        ws.sendText(send.text, true).get()
        val step = handshake.receive(next())
        return ws to (step as? ClientHandshake.Step.Ready ?: error("handshake failed: $step"))
    }

    val (first, paired) = login(Credential.Code(code))
    listOf(
        InputEvent.KeyDown(Keys.CTRL), InputEvent.KeyDown(Keys.C), InputEvent.KeyUp(Keys.C), InputEvent.KeyUp(Keys.CTRL),
        InputEvent.MouseMove(12, -7), InputEvent.ButtonDown(1), InputEvent.ButtonUp(1), InputEvent.Scroll(1, -1),
    ).forEach { first.sendText(Protocol.encode(it), true).get() }
    first.sendText("""{"t":"ping"}""", true).get()
    check(next().contains("pong"))
    first.sendClose(WebSocket.NORMAL_CLOSURE, "").get()
    Thread.sleep(300)
    val (second, again) = login(Credential.Token(paired.newToken!!))
    check(again.newToken == null)
    second.sendClose(WebSocket.NORMAL_CLOSURE, "").get()
    println("INTEROP OK with ${paired.serverName} (${paired.platform})")
}
