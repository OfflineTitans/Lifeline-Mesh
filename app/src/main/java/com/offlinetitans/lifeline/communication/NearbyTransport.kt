package com.offlinetitans.lifeline.communication

import android.content.Context
import android.util.Log
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.offlinetitans.lifeline.models.TransportStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * Thin wrapper around Google Nearby Connections (strategy P2P_CLUSTER = M-to-N topology).
 * Every phone advertises AND discovers at the same time, so any phone can be A, B or C.
 * Endpoint name = "<nodeId>|<displayName>". To avoid both sides requesting at once, the phone
 * with the lexicographically smaller nodeId initiates; the other waits a few seconds and then
 * initiates as a fallback.
 */
class NearbyTransport(context: Context, private val allowedPeers: () -> Set<String> = { emptySet() }) : MeshTransport {
    private val client: ConnectionsClient = Nearby.getConnectionsClient(context.applicationContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile override var listener: TransportListener? = null
    private val _status = MutableStateFlow(TransportStatus())
    override val status: StateFlow<TransportStatus> = _status.asStateFlow()

    private val known = ConcurrentHashMap<String, String>()      // endpointId -> endpointName
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private val connected = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var running = false
    private var localNodeId = ""
    private var localName = ""

    override fun start(nodeId: String, displayName: String) {
        if (running) return
        running = true
        localNodeId = nodeId
        localName = "$nodeId|" + displayName.replace("|", " ").take(30)
        startAdvertising()
        startDiscovery()
    }

    override fun stop() {
        running = false
        runCatching { client.stopAdvertising() }
        runCatching { client.stopDiscovery() }
        runCatching { client.stopAllEndpoints() }
        known.clear(); connecting.clear(); connected.clear()
        _status.value = TransportStatus()
    }

    /** @return payload id, or null if the frame is too large / transport is stopped. */
    override fun send(endpointId: String, bytes: ByteArray): Long? {
        if (!running || bytes.size > ConnectionsClient.MAX_BYTES_DATA_SIZE) return null
        val payload = Payload.fromBytes(bytes)
        client.sendPayload(endpointId, payload).addOnFailureListener {
            listener?.onSendResult(endpointId, payload.id, false)
        }
        return payload.id
    }

    override fun disconnect(endpointId: String) {
        runCatching { client.disconnectFromEndpoint(endpointId) }
    }

    // ---- advertising / discovery -------------------------------------------------------------

    private fun startAdvertising() {
        val options = AdvertisingOptions.Builder().setStrategy(STRATEGY).build()
        client.startAdvertising(localName, SERVICE_ID, lifecycleCallback, options)
            .addOnSuccessListener { _status.update { it.copy(advertising = true, error = null) } }
            .addOnFailureListener { e -> onStartFailure("Advertising", e) { startAdvertising() } }
    }

    private fun startDiscovery() {
        val options = DiscoveryOptions.Builder().setStrategy(STRATEGY).build()
        client.startDiscovery(SERVICE_ID, discoveryCallback, options)
            .addOnSuccessListener { _status.update { it.copy(discovering = true, error = null) } }
            .addOnFailureListener { e -> onStartFailure("Discovery", e) { startDiscovery() } }
    }

    private fun onStartFailure(kind: String, e: Exception, retry: () -> Unit) {
        val code = (e as? ApiException)?.statusCode
        if (code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING) {
            _status.update { it.copy(advertising = true) }; return
        }
        if (code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) {
            _status.update { it.copy(discovering = true) }; return
        }
        val text = "$kind failed: ${code?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: e.message}"
        Log.w(TAG, text, e)
        _status.update { it.copy(error = text) }
        if (running) scope.launch {
            delay(10_000)
            if (running) retry()
        }
    }

    private val discoveryCallback = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            val parsed = parse(info.endpointName) ?: return
            if (!PeerFilter.allows(parsed.first, allowedPeers())) return   // test-topology filter
            known[endpointId] = info.endpointName
            listener?.onDiscovered(endpointId, parsed.first, parsed.second)
            if (parsed.first == localNodeId) return
            if (connected.contains(endpointId) || connecting.contains(endpointId)) return
            requestLater(endpointId, if (localNodeId < parsed.first) 0L else 8_000L)
        }

        override fun onEndpointLost(endpointId: String) {
            known.remove(endpointId)
            listener?.onLost(endpointId)
        }
    }

    private fun requestLater(endpointId: String, baseDelayMs: Long) {
        scope.launch {
            delay(baseDelayMs + Random.nextLong(0, 1_000))
            if (running && known.containsKey(endpointId) && isAllowed(endpointId) &&
                !connected.contains(endpointId) && !connecting.contains(endpointId)
            ) request(endpointId)
        }
    }

    private fun isAllowed(endpointId: String): Boolean {
        val nodeId = known[endpointId]?.let { parse(it)?.first } ?: return allowedPeers().isEmpty()
        return PeerFilter.allows(nodeId, allowedPeers())
    }

    /**
     * Call after the test-topology filter changed: drops every connection to a phone that is no longer allowed.
     * (New connections are filtered at discovery and again when a connection is initiated.)
     */
    fun enforceFilter() {
        for (endpointId in connected.toList()) {
            if (!isAllowed(endpointId)) {
                runCatching { client.disconnectFromEndpoint(endpointId) }
                connected.remove(endpointId)
                known.remove(endpointId)
                listener?.onDisconnected(endpointId)
            }
        }
    }

    private fun request(endpointId: String) {
        connecting.add(endpointId)
        listener?.onConnecting(endpointId)
        client.requestConnection(localName, endpointId, lifecycleCallback)
            .addOnFailureListener { e ->
                connecting.remove(endpointId)
                val code = (e as? ApiException)?.statusCode
                if (code == ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) return@addOnFailureListener
                listener?.onConnectFailed(endpointId, code?.let { ConnectionsStatusCodes.getStatusCodeString(it) } ?: (e.message ?: "unknown"))
                if (running && known.containsKey(endpointId)) requestLater(endpointId, reconnectDelay(endpointId, 6_000, 12_000))
            }
    }

    /** Same tie-break as the first connection: the smaller node id retries first, so both sides do not collide. */
    private fun reconnectDelay(endpointId: String, fastMs: Long, slowMs: Long): Long {
        val peerNode = known[endpointId]?.let { parse(it)?.first } ?: return slowMs
        return if (localNodeId < peerNode) fastMs else slowMs
    }

    // ---- connection lifecycle ------------------------------------------------------------------

    private val lifecycleCallback = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            // Open mesh: every nearby phone may join (unless the test-topology filter is set).
            // Integrity comes from per-message signatures, not from the link.
            val initiator = parse(info.endpointName)
            if (initiator == null || !PeerFilter.allows(initiator.first, allowedPeers())) {
                client.rejectConnection(endpointId)
                return
            }
            connecting.add(endpointId)
            known.putIfAbsent(endpointId, info.endpointName)
            parse(info.endpointName)?.let { listener?.onDiscovered(endpointId, it.first, it.second) }
            listener?.onConnecting(endpointId)
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            connecting.remove(endpointId)
            if (result.status.isSuccess) {
                connected.add(endpointId)
                listener?.onConnected(endpointId)
            } else {
                listener?.onConnectFailed(endpointId, ConnectionsStatusCodes.getStatusCodeString(result.status.statusCode))
                if (running && known.containsKey(endpointId)) requestLater(endpointId, reconnectDelay(endpointId, 4_000, 10_000))
            }
        }

        override fun onDisconnected(endpointId: String) {
            connecting.remove(endpointId)
            connected.remove(endpointId)
            listener?.onDisconnected(endpointId)
            // Peer is probably still in range (e.g. radio hiccup): try again.
            if (running && known.containsKey(endpointId)) requestLater(endpointId, reconnectDelay(endpointId, 3_000, 10_000))
        }
    }

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            if (payload.type == Payload.Type.BYTES) payload.asBytes()?.let { listener?.onBytes(endpointId, it) }
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            when (update.status) {
                PayloadTransferUpdate.Status.SUCCESS -> listener?.onSendResult(endpointId, update.payloadId, true)
                PayloadTransferUpdate.Status.FAILURE, PayloadTransferUpdate.Status.CANCELED ->
                    listener?.onSendResult(endpointId, update.payloadId, false)
                else -> Unit
            }
        }
    }

    private fun parse(endpointName: String): Pair<String, String>? {
        val i = endpointName.indexOf('|')
        if (i <= 0) return null
        return endpointName.substring(0, i) to endpointName.substring(i + 1)
    }

    companion object {
        private const val TAG = "NearbyTransport"
        const val SERVICE_ID = "com.offlinetitans.lifeline.mesh"
        private val STRATEGY = Strategy.P2P_CLUSTER
    }
}
