package com.offlinetitans.lifeline

import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.X25519
import com.offlinetitans.lifeline.mesh.Envelope
import com.offlinetitans.lifeline.mesh.PlainBody
import com.offlinetitans.lifeline.security.Crypto
import com.offlinetitans.lifeline.testutil.SoftIdentity
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Android-side half of the interoperability proof. It reads backend/testvectors/interop-vectors.json (copied to
 * src/test/resources), produced by Node.js with fixed keys, and checks that the REAL Android code (Tink-based
 * Crypto + Envelope) produces / accepts byte-identical results. The reverse direction is covered by
 * writing build/interop/android-vector.json, which `node backend/scripts/verify-android-vector.js` opens and verifies.
 */
class CryptoInteropTest {
    private val v: JSONObject = JSONObject(
        javaClass.classLoader!!.getResourceAsStream("interop-vectors.json")!!.bufferedReader().use { it.readText() }
    )
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private val sender = v.getJSONObject("sender")
    private val responder = v.getJSONObject("responder")
    private val sealed = v.getJSONObject("sealed")

    @Test
    fun canonical_signed_bytes_match_node_including_unicode_names() {
        val plain = Envelope.fromJson(v.getJSONObject("plainEnvelope"))
        assertEquals(v.getString("plainSignedBytesHex"), hex(plain.signedBytes()))
        val sealedEnv = Envelope.fromJson(v.getJSONObject("sealedEnvelope"))
        assertEquals(v.getString("sealedSignedBytesHex"), hex(sealedEnv.signedBytes()))
    }

    @Test
    fun tink_signature_is_byte_identical_to_nodes_ed25519_signature() {
        val seed = Crypto.b64d(sender.getString("seedB64"))
        val identity = SoftIdentity(seed, Crypto.b64d(sender.getString("publicB64")))
        assertEquals(sender.getString("publicB64"), identity.publicKeyB64)
        assertEquals(sender.getString("nodeId"), identity.nodeId)
        val env = Envelope.fromJson(v.getJSONObject("plainEnvelope"))
        // Ed25519 is deterministic (RFC 8032): same key + same bytes = same signature on every implementation
        assertEquals(env.sig, Crypto.b64(identity.sign(env.signedBytes())))
        assertTrue(Crypto.verify(Crypto.b64d(env.pubKey), env.signedBytes(), Crypto.b64d(env.sig)))
        assertEquals(env.senderId, Crypto.nodeIdOf(Crypto.b64d(env.pubKey)))
    }

    @Test
    fun tampering_breaks_verification() {
        val env = Envelope.fromJson(v.getJSONObject("plainEnvelope"))
        val pub = Crypto.b64d(env.pubKey)
        assertFalse(Crypto.verify(pub, env.copy(body = env.body + " ").signedBytes(), Crypto.b64d(env.sig)))
        assertFalse(Crypto.verify(pub, env.copy(type = "SAFE").signedBytes(), Crypto.b64d(env.sig)))
        // ttl / hop / path are intentionally NOT signed
        assertTrue(Crypto.verify(pub, env.copy(ttl = 1, hop = 9, path = emptyList()).signedBytes(), Crypto.b64d(env.sig)))
    }

    @Test
    fun x25519_hkdf_chacha_steps_match_node() {
        val ephPriv = Crypto.b64d(sealed.getString("ephemeralPrivateB64"))
        val respPub = Crypto.b64d(responder.getString("x25519PublicB64"))
        assertArrayEquals(Crypto.b64d(sealed.getString("ephemeralPublicB64")), X25519.publicFromPrivate(ephPriv))
        val shared = X25519.computeSharedSecret(ephPriv, respPub)
        assertEquals(sealed.getString("sharedSecretHex"), hex(shared))
        assertEquals(sealed.getString("aeadKeyHex"), hex(Crypto.deriveKey(shared)))
    }

    @Test
    fun android_opens_a_sealed_box_created_by_node() {
        val opened = Crypto.open(Crypto.b64d(responder.getString("x25519PrivateB64")), Crypto.b64d(sealed.getString("sealedBodyB64")))
        assertEquals(sealed.getString("plaintextJson"), String(opened, Charsets.UTF_8))
        val body = PlainBody.parse(String(opened, Charsets.UTF_8))
        assertEquals(26.7606, body.lat!!, 1e-9)
        // wrong key must fail
        try {
            Crypto.open(X25519.generatePrivateKey(), Crypto.b64d(sealed.getString("sealedBodyB64")))
            fail("opening with the wrong key must throw")
        } catch (e: java.security.GeneralSecurityException) { /* expected */ }
    }

    @Test
    fun android_seal_round_trips_and_has_the_documented_layout() {
        val respPub = Crypto.b64d(responder.getString("x25519PublicB64"))
        val ephPriv = Crypto.b64d(sealed.getString("ephemeralPrivateB64"))
        val box = Crypto.seal(respPub, "hello".toByteArray(), ephPriv)
        assertArrayEquals(Crypto.b64d(sealed.getString("ephemeralPublicB64")), box.copyOfRange(0, 32))   // ephPub first
        assertEquals(32 + 12 + 5 + 16, box.size)                                                           // eph + nonce + ct + tag
        assertEquals("hello", String(Crypto.open(Crypto.b64d(responder.getString("x25519PrivateB64")), box)))
    }

    @Test
    fun ack_signature_matches_node_and_verifies() {
        val ack = v.getJSONObject("ack")
        assertEquals(ack.getString("ackBytesHex"), hex(Crypto.ackBytes(ack.getString("id"), ack.getString("status"))))
        val seed = Crypto.b64d(responder.getString("ed25519SeedB64"))
        val sig = Ed25519Sign(seed).sign(Crypto.ackBytes(ack.getString("id"), ack.getString("status")))
        assertEquals(ack.getString("sigB64"), Crypto.b64(sig))
        assertTrue(Crypto.verify(Crypto.b64d(responder.getString("ed25519PublicB64")), Crypto.ackBytes(ack.getString("id"), ack.getString("status")), sig))
    }

    @Test
    fun responder_key_string_parses_to_the_two_halves() {
        val key = Crypto.parseResponderKey(responder.getString("publicKeyB64"))!!
        assertArrayEquals(Crypto.b64d(responder.getString("x25519PublicB64")), key.encryptionKey)
        assertArrayEquals(Crypto.b64d(responder.getString("ed25519PublicB64")), key.signingKey)
        assertNull(Crypto.parseResponderKey("not base64 !!"))
        assertNull(Crypto.parseResponderKey(Crypto.b64(ByteArray(32))))
        assertNull(Crypto.parseResponderKey(""))
    }

    /** Produces what a phone would send; `node backend/scripts/verify-android-vector.js` checks it with lib.js. */
    @Test
    fun write_android_produced_envelope_for_the_node_verifier() {
        val respPub = Crypto.b64d(responder.getString("x25519PublicB64"))
        val who = SoftIdentity()
        val plaintext = Envelope.plainBody("written by the Android test \u2014 \u00e9\uD83D\uDE4F", 28.6139, 77.2090)
        val unsigned = Envelope(
            id = java.util.UUID.randomUUID().toString(), senderId = who.nodeId, senderName = "Android \uD83D\uDE4F test", type = "MEDICAL",
            priority = 3, timestamp = System.currentTimeMillis(), ttl = 7, hop = 1, sealed = true,
            body = Crypto.b64(who.seal(respPub, plaintext.toByteArray(Charsets.UTF_8))), pubKey = who.publicKeyB64, sig = "", path = emptyList()
        )
        val env = unsigned.copy(sig = Crypto.b64(who.sign(unsigned.signedBytes())))
        val out = File("build/interop").apply { mkdirs() }
        File(out, "android-vector.json").writeText(
            JSONObject().put("envelope", env.toJson()).put("plaintextJson", plaintext).toString(2)
        )
    }
}
