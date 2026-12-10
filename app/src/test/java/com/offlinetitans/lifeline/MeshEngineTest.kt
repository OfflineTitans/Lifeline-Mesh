package com.offlinetitans.lifeline

import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.X25519
import com.offlinetitans.lifeline.mesh.AckInfo
import com.offlinetitans.lifeline.mesh.Envelope
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.Origin
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.security.Crypto
import com.offlinetitans.lifeline.testutil.FakeNetwork
import com.offlinetitans.lifeline.testutil.SoftIdentity
import com.offlinetitans.lifeline.testutil.TestClock
import com.offlinetitans.lifeline.testutil.TestNode
import com.offlinetitans.lifeline.testutil.msgFrame
import com.offlinetitans.lifeline.testutil.settle
import com.offlinetitans.lifeline.testutil.signedEnvelope
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the REAL MeshEngine / Envelope / Crypto code with an in-memory transport and store.
 * They prove the relay LOGIC (forwarding, dedup, TTL, priority, acks, sealing). They do not prove radio behaviour.
 */
class MeshEngineTest {
    private val net = FakeNetwork()
    private val clock = TestClock()
    private fun node(name: String, ttl: Int = 8, key: String = "") = TestNode(net, name, clock, key, ttl)

    @Test
    fun relay_A_to_C_through_B_without_A_and_C_ever_talking() = runBlocking<Unit> {
        val a = node("A"); val b = node("B"); val c = node("C")
        net.link(a.id, b.id); net.link(b.id, c.id)
        val m = a.engine.createMessage(MessageType.SOS, "two people trapped")
        settle(net, listOf(a, b, c))

        val atB = b.store.get(m.messageId)!!
        val atC = c.store.get(m.messageId)!!
        assertEquals(1, atB.hopCount); assertEquals(2, atC.hopCount)
        assertEquals(8 - 1, atB.ttl); assertEquals(8 - 2, atC.ttl)
        assertEquals(Origin.RECEIVED, atC.origin)
        assertEquals("two people trapped", atC.text)
        assertEquals(26.7606, atC.latitude!!, 1e-9)
        // A and C never exchanged a single frame
        assertTrue(net.frames.none { (it.from == a.id && it.to == c.id) || (it.from == c.id && it.to == a.id) })
        // journey recorded in the (unsigned) path
        val path = Envelope.fromJson(JSONObject(atC.envelopeJson)).path
        assertEquals(listOf(a.id, b.id), path.map { it.nodeId })
        // hop acks: A and B know a neighbour stored it, C has nobody to forward to
        assertEquals(Status.SENT, a.store.get(m.messageId)!!.status); assertEquals(1, a.store.get(m.messageId)!!.relayedCount)
        assertEquals(Status.SENT, b.store.get(m.messageId)!!.status)
        assertEquals(Status.PENDING, c.store.get(m.messageId)!!.status)
    }

    @Test
    fun every_node_independently_stores_and_forwards_in_both_directions() = runBlocking<Unit> {
        val n = (1..4).map { node("N$it") }
        for (i in 0 until 3) net.link(n[i].id, n[i + 1].id)
        val fromEnd = n[3].engine.createMessage(MessageType.MEDICAL, "from the far end")
        val fromMiddle = n[1].engine.createMessage(MessageType.RESCUE, "from the middle")
        settle(net, n)
        for (node in n) {
            assertNotNull(node.store.get(fromEnd.messageId)); assertNotNull(node.store.get(fromMiddle.messageId))
        }
        assertEquals(3, n[0].store.get(fromEnd.messageId)!!.hopCount)
        assertEquals(1, n[0].store.get(fromMiddle.messageId)!!.hopCount)
    }

    @Test
    fun duplicates_are_dropped_in_a_triangle() = runBlocking<Unit> {
        val a = node("A"); val b = node("B"); val c = node("C")
        net.link(a.id, b.id); net.link(b.id, c.id); net.link(a.id, c.id)
        a.engine.createMessage(MessageType.SOS, "triangle")
        settle(net, listOf(a, b, c))
        listOf(a, b, c).forEach { assertEquals(1, it.store.all().size) }
        val dups = listOf(a, b, c).sumOf { it.engine.stats.value.duplicatesDropped }
        assertTrue("expected at least one dropped duplicate, got $dups", dups >= 1)
        assertTrue(net.frames.count { it.kind == "msg" } <= 6)   // bounded: no forwarding storm
    }

    @Test
    fun ttl_stops_forwarding() = runBlocking<Unit> {
        val a = node("A", ttl = 2); val b = node("B"); val c = node("C"); val d = node("D")
        net.link(a.id, b.id); net.link(b.id, c.id); net.link(c.id, d.id)
        val m = a.engine.createMessage(MessageType.SOS, "ttl 2")
        settle(net, listOf(a, b, c, d))
        assertEquals(1, b.store.get(m.messageId)!!.ttl)
        assertEquals(0, c.store.get(m.messageId)!!.ttl)       // arrived with ttl 0 ...
        assertNull(d.store.get(m.messageId))                   // ... so C does not forward it
    }

    @Test
    fun ttl_one_reaches_only_the_direct_neighbour() = runBlocking<Unit> {
        val a = node("A", ttl = 1); val b = node("B"); val c = node("C")
        net.link(a.id, b.id); net.link(b.id, c.id)
        val m = a.engine.createMessage(MessageType.SOS, "ttl 1")
        settle(net, listOf(a, b, c))
        assertEquals(0, b.store.get(m.messageId)!!.ttl)
        assertNull(c.store.get(m.messageId))
    }

    @Test
    fun highest_priority_is_sent_first() = runBlocking<Unit> {
        val a = node("A"); val b = node("B")
        a.engine.createMessage(MessageType.SAFE, "low"); clock.advance(10)
        a.engine.createMessage(MessageType.FOOD_WATER, "normal"); clock.advance(10)
        a.engine.createMessage(MessageType.RESCUE, "high"); clock.advance(10)
        a.engine.createMessage(MessageType.SOS, "critical")
        a.engine.flush()
        net.link(a.id, b.id)           // all four were created while A was alone (store-carry)
        settle(net, listOf(a, b))
        val order = net.frames.filter { it.kind == "msg" && it.from == a.id }.map { it.priority!! }
        assertEquals(listOf(3, 2, 1, 0), order)
    }

    @Test
    fun store_carry_forward_across_time_without_a_direct_path() = runBlocking<Unit> {
        val a = node("A"); val b = node("B"); val c = node("C")
        val m = a.engine.createMessage(MessageType.SOS, "carried")        // nobody around
        settle(net, listOf(a, b, c))
        assertNull(b.store.get(m.messageId))
        net.link(a.id, b.id); settle(net, listOf(a, b, c))                // B meets A
        assertNotNull(b.store.get(m.messageId))
        net.unlink(a.id, b.id)                                            // A walks away
        net.link(b.id, c.id); settle(net, listOf(a, b, c))                // B later meets C
        assertNotNull(c.store.get(m.messageId))
        assertFalse(net.isLinked(a.id, c.id))
    }

    @Test
    fun failed_transfers_are_retried_and_reconnects_do_not_resend() = runBlocking<Unit> {
        val a = node("A"); val b = node("B")
        net.link(a.id, b.id); settle(net, listOf(a, b))
        net.dropFrames = true                                            // radio failure
        val m = a.engine.createMessage(MessageType.SOS, "retry me")
        settle(net, listOf(a, b))
        assertNull(b.store.get(m.messageId))
        net.dropFrames = false
        a.engine.requestSync(); settle(net, listOf(a, b))               // the 30 s sweep does this in production
        assertNotNull(b.store.get(m.messageId))

        net.unlink(a.id, b.id); net.link(a.id, b.id)                    // reconnect
        val before = net.frames.size
        settle(net, listOf(a, b))
        assertTrue(net.frames.drop(before).none { it.kind == "msg" })   // HELLO have-list prevents resending
        assertEquals(1, b.store.all().size)
    }

    @Test
    fun forged_tampered_and_malformed_messages_are_rejected() = runBlocking<Unit> {
        val a = node("A"); val b = node("B")
        net.link(a.id, b.id); settle(net, listOf(a, b))
        val mallory = SoftIdentity()
        val good = signedEnvelope(mallory, clock)

        net.inject(b.id, a.id, msgFrame(good.copy(body = good.body.replace("injected", "FAKE"))))      // tampered body
        net.inject(b.id, a.id, msgFrame(good.copy(type = "SAFE")))                                      // tampered type
        net.inject(b.id, a.id, msgFrame(good.copy(senderId = "deadbeefdeadbeef")))                      // id not bound to key
        net.inject(b.id, a.id, msgFrame(good.copy(ttl = 99)))                                           // ttl out of range
        net.inject(b.id, a.id, msgFrame(good.copy(timestamp = clock.now() + 3 * 24 * 3600 * 1000L)))    // far future
        net.inject(b.id, a.id, "not json".toByteArray())
        b.engine.flush()
        assertEquals(0, b.store.all().size)
        assertEquals(6, b.engine.stats.value.rejectedInvalid)

        net.inject(b.id, a.id, msgFrame(good))                                                          // the untouched one is accepted
        b.engine.flush()
        assertEquals(1, b.store.all().size)
    }

    @Test
    fun ttl_hop_and_path_may_change_in_transit_without_breaking_the_signature() = runBlocking<Unit> {
        val b = node("B"); val a = node("A")
        net.link(a.id, b.id); settle(net, listOf(a, b))
        val env = signedEnvelope(SoftIdentity(), clock).let { it.copy(ttl = 3, hop = 5, path = emptyList()) }
        net.inject(b.id, a.id, msgFrame(env)); b.engine.flush()
        assertEquals(1, b.store.all().size)
    }

    @Test
    fun own_messages_expire_and_old_messages_are_not_forwarded() = runBlocking<Unit> {
        val a = node("A"); val b = node("B")
        val m = a.engine.createMessage(MessageType.SOS, "will expire")
        clock.advance(49L * 3600 * 1000)
        a.engine.requestSync(); a.engine.flush()
        assertEquals(Status.FAILED, a.store.get(m.messageId)!!.status)
        net.link(a.id, b.id); settle(net, listOf(a, b))
        assertNull(b.store.get(m.messageId))                      // older than 48 h: never forwarded
    }

    @Test
    fun flood_protection_rate_limits_a_noisy_peer() = runBlocking<Unit> {
        val a = node("A"); val b = node("B")
        net.link(a.id, b.id); settle(net, listOf(a, b))
        repeat(250) { net.inject(b.id, a.id, "{\"k\":\"hack\",\"id\":\"x\"}".toByteArray()) }
        b.engine.flush()
        assertTrue(b.engine.stats.value.rejectedInvalid >= 40)
    }

    // ---------------- encryption + responder acknowledgements ----------------

    private class Responder {
        val xPriv = X25519.generatePrivateKey()
        val xPub = X25519.publicFromPrivate(xPriv)
        val ed = Ed25519Sign.KeyPair.newKeyPair()
        val keyB64: String = Crypto.b64(xPub + ed.publicKey)
        fun ack(id: String, status: String) = AckInfo(id, status, Crypto.b64(Ed25519Sign(ed.privateKey).sign(Crypto.ackBytes(id, status))))
    }

    @Test
    fun sealed_messages_hide_text_and_location_from_relays_but_not_from_the_responder() = runBlocking<Unit> {
        val r = Responder()
        val a = node("A", key = r.keyB64); val b = node("B", key = r.keyB64); val c = node("C", key = r.keyB64)
        net.link(a.id, b.id); net.link(b.id, c.id)
        val m = a.engine.createMessage(MessageType.MEDICAL, "insulin needed")
        settle(net, listOf(a, b, c))
        assertEquals("insulin needed", a.store.get(m.messageId)!!.text)            // author keeps plaintext
        val atC = c.store.get(m.messageId)!!
        assertTrue(atC.isSealed); assertNull(atC.text); assertNull(atC.latitude)   // relays cannot read it
        val env = Envelope.fromJson(JSONObject(atC.envelopeJson))
        assertFalse(env.body.contains("insulin"))
        val opened = JSONObject(String(Crypto.open(r.xPriv, Crypto.b64d(env.body)), Charsets.UTF_8))
        assertEquals("insulin needed", opened.getString("t")); assertEquals(26.7606, opened.getDouble("la"), 1e-9)
    }

    @Test
    fun verified_responder_ack_floods_back_marks_delivered_and_stops_forwarding() = runBlocking<Unit> {
        val r = Responder()
        val a = node("A", key = r.keyB64); val b = node("B", key = r.keyB64); val c = node("C", key = r.keyB64)
        net.link(a.id, b.id); net.link(b.id, c.id)
        val m = a.engine.createMessage(MessageType.SOS, "ack me")
        settle(net, listOf(a, b, c))

        c.engine.onGatewayAcks(listOf(r.ack(m.messageId, "RECEIVED")))     // C is the gateway phone
        settle(net, listOf(a, b, c))
        for (n in listOf(a, b, c)) {
            val s = n.store.get(m.messageId)!!
            assertEquals(Status.DELIVERED, s.status); assertTrue(s.ackVerified); assertEquals("RECEIVED", s.responderStatus)
        }
        // responder moves it on: status update propagates too
        c.engine.onGatewayAcks(listOf(r.ack(m.messageId, "DISPATCHED"))); settle(net, listOf(a, b, c))
        assertEquals("DISPATCHED", a.store.get(m.messageId)!!.responderStatus)

        // a late-comer does not receive an already acknowledged message
        val d = node("D", key = r.keyB64); net.link(c.id, d.id); settle(net, listOf(a, b, c, d))
        assertNull(d.store.get(m.messageId))
    }

    @Test
    fun forged_ack_is_rejected_when_a_responder_key_is_configured() = runBlocking<Unit> {
        val r = Responder(); val other = Responder()
        val a = node("A", key = r.keyB64); val b = node("B", key = r.keyB64)
        net.link(a.id, b.id)
        val m = a.engine.createMessage(MessageType.SOS, "do not fake me")
        settle(net, listOf(a, b))
        b.engine.onGatewayAcks(listOf(other.ack(m.messageId, "RESOLVED")))   // signed by somebody else
        b.engine.onGatewayAcks(listOf(AckInfo(m.messageId, "RESOLVED", "")))  // unsigned
        settle(net, listOf(a, b))
        assertEquals(Status.SENT, a.store.get(m.messageId)!!.status); assertFalse(b.store.get(m.messageId)!!.gatewayAcked)
        assertEquals(2, b.engine.stats.value.rejectedInvalid)
    }

    @Test
    fun open_mode_accepts_unsigned_ack_but_keeps_forwarding() = runBlocking<Unit> {
        val a = node("A"); val b = node("B"); val c = node("C")
        net.link(a.id, b.id)
        val m = a.engine.createMessage(MessageType.SOS, "open mode")
        settle(net, listOf(a, b, c))
        b.engine.onGatewayAcks(listOf(AckInfo(m.messageId, "RECEIVED", null))); settle(net, listOf(a, b, c))
        val atA = a.store.get(m.messageId)!!
        assertEquals(Status.DELIVERED, atA.status); assertFalse(atA.ackVerified)
        net.link(b.id, c.id); settle(net, listOf(a, b, c))
        assertNotNull(c.store.get(m.messageId))      // unverified acks must not be able to suppress an SOS
    }
}
