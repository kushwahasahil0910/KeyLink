package com.keylink.receiver.network

import android.content.Context
import com.keylink.core.Crypto
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** Self-signed TLS identity, generated on first run and kept in private storage. */
class Identity(context: Context) {
    private val password = "keylink".toCharArray() // the file is protected by the app sandbox
    private val store: KeyStore = load(File(context.filesDir, "identity.p12"))

    val fingerprint: String = Crypto.sha256(store.getCertificate(ALIAS).encoded)

    fun sslContext(): SSLContext {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, SecureRandom()) }
    }

    private fun load(file: File): KeyStore {
        val keyStore = KeyStore.getInstance("PKCS12")
        if (file.exists()) {
            file.inputStream().use { keyStore.load(it, password) }
            return keyStore
        }
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val name = X500Name("CN=KeyLink Receiver")
        val now = System.currentTimeMillis()
        val holder = JcaX509v3CertificateBuilder(
            name, BigInteger(64, SecureRandom()), Date(now - DAY), Date(now + 3650 * DAY), name, pair.public,
        ).build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private))
        keyStore.load(null, password)
        keyStore.setKeyEntry(ALIAS, pair.private, password, arrayOf(JcaX509CertificateConverter().getCertificate(holder)))
        file.outputStream().use { keyStore.store(it, password) }
        return keyStore
    }

    private companion object {
        const val ALIAS = "keylink"
        const val DAY = 86_400_000L
    }
}
