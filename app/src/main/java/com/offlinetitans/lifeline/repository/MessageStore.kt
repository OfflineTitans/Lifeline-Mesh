package com.offlinetitans.lifeline.repository

import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.database.RelayLogEntity

/** Everything the mesh engine and the gateway sync need from storage. Room implementation: [MessageRepository]. */
interface MessageStore {
    suspend fun get(id: String): MessageEntity?
    suspend fun exists(id: String): Boolean
    /** @return true if new, false if a message with this id was already stored (duplicate). */
    suspend fun insertIfNew(m: MessageEntity): Boolean
    suspend fun recentIds(since: Long, limit: Int): List<String>
    suspend fun forwardCandidates(since: Long, limit: Int): List<MessageEntity>
    suspend fun ackedAmong(ids: List<String>): List<MessageEntity>
    suspend fun hopAcked(id: String)
    suspend fun failExpired(before: Long)
    suspend fun applyAck(id: String, status: String, verified: Boolean, sig: String?): Boolean
    suspend fun pendingUpload(limit: Int = 50): List<MessageEntity>
    suspend fun uploadedIds(since: Long, limit: Int = 200): List<String>
    suspend fun markUploaded(ids: List<String>)
    suspend fun log(e: RelayLogEntity)
}
