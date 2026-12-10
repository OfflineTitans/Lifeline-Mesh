package com.offlinetitans.lifeline.communication

import com.offlinetitans.lifeline.models.TransportStatus
import kotlinx.coroutines.flow.StateFlow

/** Events a transport reports to the mesh engine. All calls may arrive on any thread; the engine only enqueues them. */
interface TransportListener {
    fun onDiscovered(endpointId: String, nodeId: String, name: String)
    fun onLost(endpointId: String)
    fun onConnecting(endpointId: String)
    fun onConnected(endpointId: String)
    fun onConnectFailed(endpointId: String, reason: String)
    fun onDisconnected(endpointId: String)
    fun onBytes(endpointId: String, bytes: ByteArray)
    fun onSendResult(endpointId: String, payloadId: Long, success: Boolean)
}

/** The radio layer. Production = [NearbyTransport] (Google Nearby Connections). */
interface MeshTransport {
    var listener: TransportListener?
    val status: StateFlow<TransportStatus>
    fun start(nodeId: String, displayName: String)
    fun stop()
    /** @return payload id, or null if the frame cannot be sent (too large / transport stopped). */
    fun send(endpointId: String, bytes: ByteArray): Long?
    fun disconnect(endpointId: String)
}

/** Optional test-topology filter: only talk to the listed node ids (empty set = everybody). */
object PeerFilter {
    fun allows(nodeId: String, allowed: Set<String>): Boolean = allowed.isEmpty() || nodeId.lowercase() in allowed
    fun parse(csv: String): Set<String> =
        csv.split(',', ' ', ';', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
}
