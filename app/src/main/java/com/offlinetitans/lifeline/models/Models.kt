package com.offlinetitans.lifeline.models

/** Message categories offered on the home screen. */
enum class MessageType(val code: String, val label: String, val emoji: String, val defaultPriority: Int) {
    SOS("SOS", "SOS", "🆘", Priority.CRITICAL),
    MEDICAL("MEDICAL", "Medical emergency", "🩺", Priority.CRITICAL),
    RESCUE("RESCUE", "Need rescue", "🚁", Priority.HIGH),
    FOOD_WATER("FOOD_WATER", "Need food & water", "💧", Priority.NORMAL),
    SAFE("SAFE", "I'm safe", "✅", Priority.LOW),
    INFO("INFO", "Info", "ℹ️", Priority.NORMAL);

    companion object {
        fun from(code: String): MessageType = values().firstOrNull { it.code == code } ?: INFO
    }
}

object Priority {
    const val LOW = 0
    const val NORMAL = 1
    const val HIGH = 2
    const val CRITICAL = 3

    fun label(p: Int) = when (p) {
        CRITICAL -> "Critical"
        HIGH -> "High"
        NORMAL -> "Normal"
        else -> "Low"
    }
}

/** Delivery status of a message as seen by THIS device. */
object Status {
    const val PENDING = "PENDING"     // stored, not yet confirmed by any neighbour
    const val SENT = "SENT"           // at least one neighbour confirmed it stored the message
    const val DELIVERED = "DELIVERED" // a gateway/responder acknowledged it
    const val FAILED = "FAILED"       // own message expired without ever reaching a neighbour
}

object Origin {
    const val LOCAL = "LOCAL"
    const val RECEIVED = "RECEIVED"
}

enum class PeerState { DISCOVERED, CONNECTING, CONNECTED, DISCONNECTED }

data class PeerInfo(
    val nodeId: String,
    val name: String,
    val state: PeerState,
    val lastSeen: Long,
    val sentToPeer: Int,
    val receivedFromPeer: Int
)

data class MeshStats(
    val duplicatesDropped: Int = 0,
    val rejectedInvalid: Int = 0,
    val messagesReceived: Int = 0,
    val messagesForwarded: Int = 0,
    val acksSeen: Int = 0
)

data class TransportStatus(
    val advertising: Boolean = false,
    val discovering: Boolean = false,
    val error: String? = null
)
