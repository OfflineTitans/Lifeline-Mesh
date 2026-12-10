package com.offlinetitans.lifeline.security

import com.google.crypto.tink.subtle.ChaCha20Poly1305
import com.google.crypto.tink.subtle.Ed25519Verify
import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import java.security.MessageDigest
import java.util.Base64

/** Responder public keys: X25519 (encryption) + Ed25519 (verifying acknowledgements). */
class ResponderKey(val encryptionKey: ByteArray, val signingKey: ByteArray)

/**
 * Stateless crypto helpers: no Android classes, so they run in plain JVM unit tests.
 * Algorithms (all standard, none invented): Ed25519, X25519, HKDF-SHA256, ChaCha20-Poly1305 (RFC 8439).
 *
 * Sealed box layout:  ephemeralPublic(32) || nonce(12) || ciphertext || tag(16)
 *   key = HKDF-SHA256(ikm = X25519(ephPriv, responderPub), salt = empty, info = "lifeline-v1", L = 32)
 *   AEAD = ChaCha20-Poly1305 with associated data = ephemeralPublic
 */
object Crypto {
    private val HKDF_INFO = "lifeline-v1".toByteArray(Charsets.UTF_8)

    fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
    fun b64d(s: String): ByteArray = Base64.getDecoder().decode(s)

    /** Node id = first 8 bytes of SHA-256(public key) as lowercase hex. Binds the id to the key. */
    fun nodeIdOf(publicKey: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(publicKey).take(8).joinToString("") { "%02x".format(it) }

    fun verify(publicKey: ByteArray, data: ByteArray, signature: ByteArray): Boolean = try {
        Ed25519Verify(publicKey).verify(signature, data)
        true
    } catch (e: Exception) {
        false
    }

    /** Parses the 64-byte responder key string (base64), or null if blank/invalid. */
    fun parseResponderKey(text: String): ResponderKey? {
        if (text.isBlank()) return null
        return try {
            val raw = b64d(text.trim())
            if (raw.size != 64) null else ResponderKey(raw.copyOfRange(0, 32), raw.copyOfRange(32, 64))
        } catch (e: Exception) {
            null
        }
    }

    /** Bytes the responder signs to acknowledge a message / status. Same string as backend/lib.js signAck(). */
    fun ackBytes(id: String, status: String): ByteArray = "LLM-ACK|$id|$status".toByteArray(Charsets.UTF_8)

    fun deriveKey(sharedSecret: ByteArray): ByteArray =
        Hkdf.computeHkdf("HmacSha256", sharedSecret, ByteArray(0), HKDF_INFO, 32)

    fun seal(
        responderEncryptionKey: ByteArray,
        plaintext: ByteArray,
        ephemeralPrivate: ByteArray = X25519.generatePrivateKey()
    ): ByteArray {
        val ephPub = X25519.publicFromPrivate(ephemeralPrivate)
        val key = deriveKey(X25519.computeSharedSecret(ephemeralPrivate, responderEncryptionKey))
        // Tink returns nonce(12) || ciphertext || tag(16)
        return ephPub + ChaCha20Poly1305(key).encrypt(plaintext, ephPub)
    }

    /** Opens a sealed box with the responder's X25519 private key (used by tests; phones never hold that key). */
    fun open(responderPrivate: ByteArray, sealed: ByteArray): ByteArray {
        require(sealed.size >= 32 + 12 + 16) { "sealed body too short" }
        val ephPub = sealed.copyOfRange(0, 32)
        val key = deriveKey(X25519.computeSharedSecret(responderPrivate, ephPub))
        return ChaCha20Poly1305(key).decrypt(sealed.copyOfRange(32, sealed.size), ephPub)
    }
}
