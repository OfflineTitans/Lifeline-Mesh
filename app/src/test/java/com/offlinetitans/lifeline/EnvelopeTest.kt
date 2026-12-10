package com.offlinetitans.lifeline

import com.offlinetitans.lifeline.mesh.Envelope
import com.offlinetitans.lifeline.mesh.PathHop
import com.offlinetitans.lifeline.mesh.PlainBody
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.Priority
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvelopeTest {
    private val base = Envelope(
        id = "0f8fad5b-d9cb-469f-a165-70867728950e", senderId = "aaaaaaaaaaaaaaaa", senderName = "A", type = "SOS", priority = 3,
        timestamp = 1_800_000_000_000L, ttl = 8, hop = 0, sealed = false, body = "{}", pubKey = "pk", sig = "sig", path = emptyList()
    )

    @Test fun json_round_trip_keeps_every_field() {
        val e = base.copy(path = listOf(PathHop("n1", "Name", 5L), PathHop("n2", "", 6L)))
        assertEquals(e, Envelope.fromJson(JSONObject(e.toJson().toString())))
    }

    @Test fun validation_limits() {
        val now = base.timestamp
        assertNull(base.validate(now))
        assertEquals("ttl out of range", base.copy(ttl = Envelope.MAX_TTL + 1).validate(now))
        assertEquals("ttl out of range", base.copy(ttl = -1).validate(now))
        assertEquals("bad priority", base.copy(priority = 4).validate(now))
        assertEquals("body too large", base.copy(body = "x".repeat(6001)).validate(now))
        assertEquals("path too long", base.copy(path = List(17) { PathHop("n", "", 0) }).validate(now))
        assertEquals("timestamp in the future", base.copy(timestamp = now + 25L * 3600 * 1000).validate(now))
    }

    @Test fun signed_bytes_ignore_ttl_hop_path_and_signature_but_cover_everything_else() {
        val b = base.signedBytes().toList()
        assertEquals(b, base.copy(ttl = 1, hop = 9, path = listOf(PathHop("x", "y", 1)), sig = "other").signedBytes().toList())
        for (changed in listOf(base.copy(id = base.id + "1"), base.copy(senderId = "bbbbbbbbbbbbbbbb"), base.copy(senderName = "B"),
            base.copy(type = "SAFE"), base.copy(priority = 2), base.copy(timestamp = 1), base.copy(sealed = true), base.copy(body = "{ }"))) {
            assertTrue(b != changed.signedBytes().toList())
        }
    }

    @Test fun length_prefix_prevents_field_boundary_ambiguity() {
        val x = base.copy(senderName = "ab", type = "c").signedBytes().toList()
        val y = base.copy(senderName = "a", type = "bc").signedBytes().toList()
        assertTrue(x != y)
    }

    @Test fun plain_body_round_trip_and_location_range_check() {
        val json = Envelope.plainBody("hi", 10.5, 20.5)
        val p = PlainBody.parse(json)
        assertEquals("hi", p.text); assertEquals(10.5, p.lat!!, 0.0); assertEquals(20.5, p.lon!!, 0.0)
        assertNull(PlainBody.parse("""{"t":"x","la":999,"lo":1}""").lat)           // out-of-range latitude dropped
        assertNull(PlainBody.parse(Envelope.plainBody("no gps", null, null)).lat)   // location is optional
    }

    @Test fun message_types_have_expected_priorities() {
        assertEquals(Priority.CRITICAL, MessageType.SOS.defaultPriority)
        assertEquals(Priority.CRITICAL, MessageType.MEDICAL.defaultPriority)
        assertEquals(Priority.HIGH, MessageType.RESCUE.defaultPriority)
        assertEquals(Priority.NORMAL, MessageType.FOOD_WATER.defaultPriority)
        assertEquals(Priority.LOW, MessageType.SAFE.defaultPriority)
        assertEquals(MessageType.INFO, MessageType.from("garbage"))
    }
}
