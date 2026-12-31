package com.keylink.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

const val PROTOCOL_VERSION = 1
const val DEFAULT_PORT = 8765
const val MAX_MESSAGE = 512
const val SERVICE_TYPE = "_keylink._tcp."
const val PING_INTERVAL_MS = 3000L
const val IDLE_TIMEOUT_MS = 10000L

object Protocol {
    fun encode(e: InputEvent): String = when (e) {
        is InputEvent.KeyDown -> """{"t":"kd","k":${e.key}}"""
        is InputEvent.KeyUp -> """{"t":"ku","k":${e.key}}"""
        is InputEvent.MouseMove -> """{"t":"mm","x":${e.dx},"y":${e.dy}}"""
        is InputEvent.ButtonDown -> """{"t":"bd","b":${e.button}}"""
        is InputEvent.ButtonUp -> """{"t":"bu","b":${e.button}}"""
        is InputEvent.Scroll -> """{"t":"sc","v":${e.v},"h":${e.h}}"""
        InputEvent.ReleaseAll -> """{"t":"ra"}"""
    }

    private fun int(m: Map<String, Any>, name: String, range: IntRange): Int? {
        val v = m[name] as? Long ?: return null
        return if (v >= range.first && v <= range.last) v.toInt() else null
    }

    /** Null means the message is not a valid input command. */
    fun decode(m: Map<String, Any>): InputEvent? = when (m["t"]) {
        "kd" -> int(m, "k", 0..255)?.takeIf(Keys::isValid)?.let { InputEvent.KeyDown(it) }
        "ku" -> int(m, "k", 0..255)?.takeIf(Keys::isValid)?.let { InputEvent.KeyUp(it) }
        "mm" -> int(m, "x", -2000..2000)?.let { x -> int(m, "y", -2000..2000)?.let { InputEvent.MouseMove(x, it) } }
        "bd" -> int(m, "b", 1..4)?.takeIf(Buttons::isValid)?.let { InputEvent.ButtonDown(it) }
        "bu" -> int(m, "b", 1..4)?.takeIf(Buttons::isValid)?.let { InputEvent.ButtonUp(it) }
        "sc" -> int(m, "v", -50..50)?.let { v -> int(m, "h", -50..50)?.let { InputEvent.Scroll(v, it) } }
        "ra" -> InputEvent.ReleaseAll
        else -> null
    }
}

object Crypto {
    private val random = SecureRandom()
    private const val CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ"

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun randomHex(bytes: Int) = hex(ByteArray(bytes).also(random::nextBytes))
    fun sha256(b: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(b))
    fun newCode() = String(CharArray(8) { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] })
    fun normalizeCode(s: String) = s.uppercase().filter { it in CODE_ALPHABET }
    fun equal(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    fun pairingKey(code: String, serverNonceHex: String): ByteArray {
        val salt = serverNonceHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val spec = PBEKeySpec(normalizeCode(code).toCharArray(), salt, 100_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    /** Binds the pairing code to the TLS certificate, so an interceptor cannot relay it. */
    fun proof(key: ByteArray, role: String, fingerprint: String, clientNonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return hex(mac.doFinal("$role|$fingerprint|$clientNonce".toByteArray()))
    }
}
