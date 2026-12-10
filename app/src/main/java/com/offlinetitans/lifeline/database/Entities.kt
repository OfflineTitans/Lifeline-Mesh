package com.offlinetitans.lifeline.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "messages", indices = [Index("timestamp"), Index("origin")])
data class MessageEntity(
    @PrimaryKey val messageId: String,
    val senderId: String,
    val senderName: String,
    val type: String,
    /** Plain text. Null when the body is sealed for responders and this device is not the author. */
    val text: String?,
    val timestamp: Long,
    val latitude: Double?,
    val longitude: Double?,
    val priority: Int,
    /** Remaining forwards allowed. 0 = never forward again. */
    val ttl: Int,
    val hopCount: Int,
    val origin: String,
    val status: String,
    val isSealed: Boolean,
    val signatureValid: Boolean,
    /** The signed wire envelope exactly as stored; used to forward the message. */
    val envelopeJson: String,
    val receivedAt: Long,
    val relayedCount: Int = 0,
    val gatewayAcked: Boolean = false,
    val ackVerified: Boolean = false,
    val uploaded: Boolean = false,
    val responderStatus: String? = null,
    /** Responder signature over the ack (forwarded unchanged so other phones can verify it). */
    val ackSig: String? = null
)

@Entity(tableName = "relay_log", indices = [Index("messageId")])
data class RelayLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: String,
    val peerId: String,
    val peerName: String,
    /** OUT, IN, HOP_ACK, GATEWAY_ACK */
    val direction: String,
    val success: Boolean,
    val detail: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
