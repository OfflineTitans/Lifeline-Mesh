package com.offlinetitans.lifeline

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.offlinetitans.lifeline.database.AppDatabase
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.repository.MessageRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Instrumented test (needs a device/emulator): checks the real Room SQL behind MessageStore. NOT run in this delivery. */
@RunWith(AndroidJUnit4::class)
class MessageDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: MessageRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        repo = MessageRepository(db)
    }

    @After fun tearDown() = db.close()

    private fun msg(id: String, priority: Int, ts: Long, ttl: Int = 5, origin: String = "RECEIVED", status: String = "PENDING") = MessageEntity(
        messageId = id, senderId = "s", senderName = "S", type = "SOS", text = "t", timestamp = ts, latitude = null, longitude = null,
        priority = priority, ttl = ttl, hopCount = 0, origin = origin, status = status, isSealed = false, signatureValid = true,
        envelopeJson = "{}", receivedAt = ts
    )

    @Test fun duplicate_insert_is_reported() = runBlocking<Unit> {
        assertTrue(repo.insertIfNew(msg("a", 1, 10)))
        assertFalse(repo.insertIfNew(msg("a", 3, 99)))
        assertEquals(10L, repo.get("a")!!.timestamp)
    }

    @Test fun forward_candidates_are_priority_ordered_and_respect_ttl_age_and_verified_acks() = runBlocking<Unit> {
        repo.insertIfNew(msg("low", 0, 100)); repo.insertIfNew(msg("crit-old", 3, 100)); repo.insertIfNew(msg("crit-new", 3, 200))
        repo.insertIfNew(msg("ttl0", 3, 300, ttl = 0)); repo.insertIfNew(msg("ancient", 3, 1))
        repo.insertIfNew(msg("acked", 3, 400)); repo.applyAck("acked", "RECEIVED", true, "sig")
        repo.insertIfNew(msg("acked-unverified", 2, 150)); repo.applyAck("acked-unverified", "RECEIVED", false, null)
        val ids = repo.forwardCandidates(since = 50, limit = 10).map { it.messageId }
        assertEquals(listOf("crit-new", "crit-old", "acked-unverified", "low"), ids)
    }

    @Test fun hop_ack_and_expiry_transitions() = runBlocking<Unit> {
        repo.insertIfNew(msg("m", 3, 100, origin = "LOCAL")); repo.insertIfNew(msg("n", 3, 100, origin = "LOCAL"))
        repo.hopAcked("m")
        assertEquals("SENT", repo.get("m")!!.status); assertEquals(1, repo.get("m")!!.relayedCount)
        repo.failExpired(before = 1000)
        assertEquals("FAILED", repo.get("n")!!.status); assertEquals("SENT", repo.get("m")!!.status)
    }

    @Test fun ack_is_idempotent_and_verification_is_never_downgraded() = runBlocking<Unit> {
        repo.insertIfNew(msg("m", 3, 100))
        assertTrue(repo.applyAck("m", "RECEIVED", true, "s"))
        assertFalse(repo.applyAck("m", "RECEIVED", true, "s"))
        assertFalse(repo.applyAck("m", "RECEIVED", false, null))   // an unverified repeat must not clear `ackVerified`
        assertTrue(repo.get("m")!!.ackVerified)
        assertTrue(repo.applyAck("m", "DISPATCHED", true, "s2"))
    }

    @Test fun upload_bookkeeping() = runBlocking<Unit> {
        repo.insertIfNew(msg("a", 1, 100)); repo.insertIfNew(msg("b", 3, 200))
        assertEquals(listOf("b", "a"), repo.pendingUpload(10).map { it.messageId })
        repo.markUploaded(listOf("b"))
        assertEquals(listOf("a"), repo.pendingUpload(10).map { it.messageId })
        assertEquals(listOf("b"), repo.uploadedIds(0, 10))
    }
}
