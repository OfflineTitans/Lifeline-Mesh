package com.offlinetitans.lifeline.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageDao {
    /** Returns -1 when a row with the same messageId already exists (= duplicate). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(m: MessageEntity): Long

    @Query("SELECT * FROM messages ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE messageId = :id")
    fun observe(id: String): Flow<MessageEntity?>

    @Query("SELECT * FROM messages WHERE messageId = :id")
    suspend fun get(id: String): MessageEntity?

    @Query("SELECT COUNT(*) FROM messages WHERE messageId = :id")
    suspend fun count(id: String): Int

    /** Ids advertised to a neighbour in HELLO so it does not resend what we already hold. */
    @Query("SELECT messageId FROM messages WHERE timestamp > :since ORDER BY priority DESC, timestamp DESC LIMIT :limit")
    suspend fun recentIds(since: Long, limit: Int): List<String>

    /** Messages that may still be forwarded (ttl left, not acknowledged by a verified responder ack). */
    @Query(
        "SELECT * FROM messages WHERE timestamp > :since AND ttl > 0 AND signatureValid = 1 " +
            "AND NOT (gatewayAcked = 1 AND ackVerified = 1) ORDER BY priority DESC, timestamp DESC LIMIT :limit"
    )
    suspend fun forwardCandidates(since: Long, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE gatewayAcked = 1 AND messageId IN (:ids)")
    suspend fun ackedAmong(ids: List<String>): List<MessageEntity>

    @Query(
        "UPDATE messages SET relayedCount = relayedCount + 1, " +
            "status = CASE WHEN status = 'PENDING' THEN 'SENT' ELSE status END WHERE messageId = :id"
    )
    suspend fun hopAcked(id: String)

    @Query(
        "UPDATE messages SET gatewayAcked = 1, ackVerified = :verified, responderStatus = :st, " +
            "ackSig = :sig, status = 'DELIVERED' WHERE messageId = :id"
    )
    suspend fun setAck(id: String, st: String, verified: Boolean, sig: String?)

    @Query("UPDATE messages SET status = 'FAILED' WHERE origin = 'LOCAL' AND status = 'PENDING' AND timestamp < :before")
    suspend fun failExpired(before: Long)

    @Query("SELECT * FROM messages WHERE uploaded = 0 AND signatureValid = 1 ORDER BY priority DESC, timestamp ASC LIMIT :limit")
    suspend fun pendingUpload(limit: Int): List<MessageEntity>

    @Query("SELECT messageId FROM messages WHERE uploaded = 1 AND timestamp > :since LIMIT :limit")
    suspend fun uploadedIds(since: Long, limit: Int): List<String>

    @Query("UPDATE messages SET uploaded = 1 WHERE messageId IN (:ids)")
    suspend fun markUploaded(ids: List<String>)

    @Query("DELETE FROM messages")
    suspend fun clear()
}

@Dao
interface RelayLogDao {
    @Insert
    suspend fun insert(e: RelayLogEntity)

    @Query("SELECT * FROM relay_log WHERE messageId = :id ORDER BY timestamp ASC")
    fun observeFor(id: String): Flow<List<RelayLogEntity>>

    @Query("DELETE FROM relay_log")
    suspend fun clear()
}
