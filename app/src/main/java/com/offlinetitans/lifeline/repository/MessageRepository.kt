package com.offlinetitans.lifeline.repository

import com.offlinetitans.lifeline.database.AppDatabase
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.database.RelayLogEntity
import kotlinx.coroutines.flow.Flow

class MessageRepository(private val db: AppDatabase) : MessageStore {
    private val dao = db.messageDao()
    private val logDao = db.relayLogDao()

    val messages: Flow<List<MessageEntity>> = dao.observeAll()
    fun observe(id: String): Flow<MessageEntity?> = dao.observe(id)
    fun relayLog(id: String): Flow<List<RelayLogEntity>> = logDao.observeFor(id)

    override suspend fun get(id: String) = dao.get(id)
    override suspend fun exists(id: String) = dao.count(id) > 0

    /** @return true if the message was new, false if it was a duplicate. */
    override suspend fun insertIfNew(m: MessageEntity): Boolean = dao.insert(m) != -1L

    override suspend fun recentIds(since: Long, limit: Int) = dao.recentIds(since, limit)
    override suspend fun forwardCandidates(since: Long, limit: Int) = dao.forwardCandidates(since, limit)
    override suspend fun ackedAmong(ids: List<String>): List<MessageEntity> =
        ids.chunked(400).flatMap { dao.ackedAmong(it) }

    override suspend fun hopAcked(id: String) = dao.hopAcked(id)
    override suspend fun failExpired(before: Long) = dao.failExpired(before)

    /**
     * Applies a responder acknowledgement.
     * @return true if anything changed (new ack, new responder status, or verification upgrade).
     */
    override suspend fun applyAck(id: String, status: String, verified: Boolean, sig: String?): Boolean {
        val m = dao.get(id) ?: return false
        val newVerified = verified || m.ackVerified
        if (m.gatewayAcked && m.responderStatus == status && m.ackVerified == newVerified) return false
        dao.setAck(id, status, newVerified, sig)
        return true
    }

    override suspend fun pendingUpload(limit: Int) = dao.pendingUpload(limit)
    override suspend fun uploadedIds(since: Long, limit: Int) = dao.uploadedIds(since, limit)
    override suspend fun markUploaded(ids: List<String>) {
        ids.chunked(400).forEach { dao.markUploaded(it) }
    }

    override suspend fun log(e: RelayLogEntity) = logDao.insert(e)

    suspend fun clearAll() {
        dao.clear()
        logDao.clear()
    }
}
