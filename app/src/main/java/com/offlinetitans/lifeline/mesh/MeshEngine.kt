package com.offlinetitans.lifeline.mesh

import android.util.Log
import com.offlinetitans.lifeline.communication.MeshTransport
import com.offlinetitans.lifeline.communication.TransportListener
import com.offlinetitans.lifeline.data.SettingsSource
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.database.RelayLogEntity
import com.offlinetitans.lifeline.models.MeshStats
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.Origin
import com.offlinetitans.lifeline.models.PeerInfo
import com.offlinetitans.lifeline.models.PeerState
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.repository.MessageStore
import com.offlinetitans.lifeline.security.Crypto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.round

data class AckInfo(val id: String, val status: String, val sig: String?)

/**
 * Store-carry-forward engine.
 *
 *  - Every message is persisted (the "store").
 *  - A phone keeps it while it is younger than MAX_AGE_MS and ttl > 0 (the "carry").
 *  - When a neighbour connects (or a new message appears) every message the neighbour does not hold yet is sent
 *    to it, highest priority first (the "forward"). The neighbour verifies, stores, answers with a hop-ack and
 *    forwards to ITS other neighbours. TTL is decremented and hop count incremented per forward.
 *  - Duplicates are detected by messageId, dropped, but still hop-acked.
 *
 * Every phone runs this same code, so each one independently receives, stores and forwards.
 * All state changes run on ONE consumer coroutine (event queue): no locking needed, callbacks keep their order.
 * The engine only depends on interfaces ([MeshTransport], [MessageStore], [Identity], ...), so the real engine
 * is unit-tested on the JVM with an in-memory transport (see app/src/test).
 */
class MeshEngine(
    private val store: MessageStore,
    private val identity: Identity,
    private val settings: SettingsSource,
    private val location: LocationSource,
    private val transport: MeshTransport,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : TransportListener {

    private class PeerRuntime(val endpointId: String) {
        var nodeId = ""
        var name = ""
        var state = PeerState.DISCOVERED
        var helloReceived = false
        val have = HashSet<String>()          // ids the peer is known to hold
        val awaitingAck = HashSet<String>()   // ids sent, hop-ack not yet received
        val ackSent = HashSet<String>()       // responder acks already pushed to this peer
        var windowStart = 0L
        var windowCount = 0
    }

    private class PeerRecord(val nodeId: String) {
        var name = ""
        var lastSeen = 0L
        var sent = 0
        var received = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val peers = HashMap<String, PeerRuntime>()          // endpointId -> runtime (event thread only)
    private val records = HashMap<String, PeerRecord>()         // nodeId -> record (event thread only)
    private val pendingSends = ConcurrentHashMap<Long, Pair<String, String>>() // payloadId -> (messageId, endpointId)

    private val _peerList = MutableStateFlow<List<PeerInfo>>(emptyList())
    val peerList: StateFlow<List<PeerInfo>> = _peerList.asStateFlow()
    private val _stats = MutableStateFlow(MeshStats())
    val stats: StateFlow<MeshStats> = _stats.asStateFlow()
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()
    val transportStatus = transport.status

    /** Called after a message was stored (created or received) so the gateway sync can run. */
    @Volatile var onMessageStored: (() -> Unit)? = null

    private var sweeper: Job? = null

    init {
        scope.launch {
            for (event in events) {
                try {
                    event()
                } catch (t: Throwable) {
                    Log.e(TAG, "event failed", t)
                }
            }
        }
    }

    private fun now(): Long = clock()

    private fun post(block: suspend () -> Unit) {
        events.trySend(block)
    }

    // ---- lifecycle ----------------------------------------------------------------------------

    fun start() {
        if (_running.value) return
        _running.value = true
        transport.listener = this
        transport.start(identity.nodeId, settings.value.displayName)
        sweeper?.cancel()
        sweeper = scope.launch {
            while (isActive) {
                delay(SWEEP_INTERVAL_MS)
                post { sweep() }
            }
        }
    }

    fun stop() {
        if (!_running.value) return
        _running.value = false
        sweeper?.cancel()
        transport.stop()
        post {
            peers.clear()
            pendingSends.clear()
            publish()
        }
    }

    /** Expire old own messages and retry every transfer that failed earlier (also runs every 30 s). */
    fun requestSync() {
        post { sweep() }
    }

    /** Suspends until every event queued before this call has been processed (used by tests). */
    suspend fun flush() {
        val done = CompletableDeferred<Unit>()
        post { done.complete(Unit) }
        done.await()
    }

    // ---- creating messages ------------------------------------------------------------------------

    /**
     * Creates, signs, stores and (if neighbours are connected) immediately forwards a message.
     * Works with no GPS, no neighbours and no network: the message simply waits in the store.
     */
    suspend fun createMessage(
        type: MessageType,
        text: String?,
        attachLocation: Boolean = true,
        fixedLocation: GeoFix? = null
    ): MessageEntity {
        val s = settings.value
        val fix = (if (attachLocation) location.current() else null) ?: fixedLocation
        val lat = fix?.latitude
        val lon = fix?.longitude
        val cleanText = text?.trim()?.take(280)?.ifBlank { null }
        val responder = Crypto.parseResponderKey(s.responderKey)
        val sealed = responder != null

        // Privacy: when the body is NOT sealed, relays can read it, so optionally blur the position (~1 km).
        val exposedLat = if (!sealed && s.roundLocationWhenOpen && lat != null) round(lat * 100) / 100 else lat
        val exposedLon = if (!sealed && s.roundLocationWhenOpen && lon != null) round(lon * 100) / 100 else lon
        val plain = Envelope.plainBody(cleanText, exposedLat, exposedLon)
        val body = if (responder != null) {
            Crypto.b64(identity.seal(responder.encryptionKey, plain.toByteArray(Charsets.UTF_8)))
        } else plain

        val id = UUID.randomUUID().toString()
        val ts = now()
        val unsigned = Envelope(
            id = id, senderId = identity.nodeId, senderName = s.displayName, type = type.code,
            priority = type.defaultPriority, timestamp = ts, ttl = s.defaultTtl.coerceIn(1, Envelope.MAX_TTL),
            hop = 0, sealed = sealed, body = body, pubKey = identity.publicKeyB64, sig = "", path = emptyList()
        )
        val env = unsigned.copy(sig = Crypto.b64(identity.sign(unsigned.signedBytes())))

        val entity = MessageEntity(
            messageId = id, senderId = env.senderId, senderName = env.senderName, type = env.type,
            text = cleanText, timestamp = ts, latitude = lat, longitude = lon, priority = env.priority,
            ttl = env.ttl, hopCount = 0, origin = Origin.LOCAL, status = Status.PENDING,
            isSealed = sealed, signatureValid = true, envelopeJson = env.toJson().toString(), receivedAt = ts
        )
        store.insertIfNew(entity)
        post { pushToAll() }
        onMessageStored?.invoke()
        return entity
    }

    /** Creates a fresh message with the same content (used for FAILED messages). */
    suspend fun resend(old: MessageEntity): MessageEntity {
        val fixed = if (old.latitude != null && old.longitude != null) GeoFix(old.latitude, old.longitude) else null
        return createMessage(MessageType.from(old.type), old.text, attachLocation = false, fixedLocation = fixed)
    }

    // ---- TransportListener (any thread -> only enqueue) -----------------------------------------------

    override fun onDiscovered(endpointId: String, nodeId: String, name: String) = post {
        val p = peers.getOrPut(endpointId) { PeerRuntime(endpointId) }
        p.nodeId = nodeId; p.name = name
        if (p.state == PeerState.DISCONNECTED) p.state = PeerState.DISCOVERED
        val r = records.getOrPut(nodeId) { PeerRecord(nodeId) }
        r.name = name; r.lastSeen = now()
        publish()
    }

    override fun onLost(endpointId: String) = post {
        peers[endpointId]?.let { if (it.state != PeerState.CONNECTED) it.state = PeerState.DISCONNECTED }
        publish()
    }

    override fun onConnecting(endpointId: String) = post {
        val p = peers.getOrPut(endpointId) { PeerRuntime(endpointId) }
        if (p.state != PeerState.CONNECTED) p.state = PeerState.CONNECTING
        publish()
    }

    override fun onConnected(endpointId: String) = post {
        val p = peers.getOrPut(endpointId) { PeerRuntime(endpointId) }
        p.state = PeerState.CONNECTED
        // A fresh PeerRuntime is created for every connection (cleared in onDisconnected), so nothing is reset here:
        // a HELLO that raced ahead of this callback must not be thrown away.
        touch(p)
        sendHello(p)
        publish()
        if (p.helloReceived) pushTo(p)
    }

    override fun onConnectFailed(endpointId: String, reason: String) = post {
        Log.w(TAG, "connect failed $endpointId: $reason")
        peers[endpointId]?.let { if (it.state != PeerState.CONNECTED) it.state = PeerState.DISCOVERED }
        publish()
    }

    override fun onDisconnected(endpointId: String) = post {
        peers[endpointId]?.let {
            it.state = PeerState.DISCONNECTED
            it.helloReceived = false; it.have.clear(); it.awaitingAck.clear(); it.ackSent.clear()
        }
        pendingSends.entries.removeIf { it.value.second == endpointId }
        publish()
    }

    override fun onBytes(endpointId: String, bytes: ByteArray) = post {
        val p = peers.getOrPut(endpointId) { PeerRuntime(endpointId) }
        touch(p)
        if (!allowFrame(p)) return@post
        try {
            val o = JSONObject(String(bytes, Charsets.UTF_8))
            when (o.optString("k")) {
                "hello" -> handleHello(p, o)
                "msg" -> handleMsg(p, o)
                "hack" -> handleHopAck(p, o)
                "gack" -> handleGatewayAck(p, o)
                else -> reject("unknown frame")
            }
        } catch (e: Exception) {
            reject("malformed frame: ${e.javaClass.simpleName}")
        }
    }

    override fun onSendResult(endpointId: String, payloadId: Long, success: Boolean) = post {
        val (messageId, _) = pendingSends.remove(payloadId) ?: return@post
        val p = peers[endpointId]
        if (!success) {
            // Forget the optimistic state so the message is retried on the next push/sweep.
            p?.have?.remove(messageId); p?.awaitingAck?.remove(messageId)
            store.log(RelayLogEntity(messageId = messageId, peerId = p?.nodeId ?: endpointId, peerName = p?.name ?: "?",
                direction = "OUT", success = false, detail = "transfer failed", timestamp = now()))
        }
    }

    // ---- protocol handlers ---------------------------------------------------------------------------------

    private suspend fun sendHello(p: PeerRuntime) {
        val ids = store.recentIds(now() - MAX_AGE_MS, 300)
        val o = JSONObject().put("k", "hello").put("nid", identity.nodeId)
            .put("name", settings.value.displayName).put("have", JSONArray(ids))
        sendFrame(p, o, null)
    }

    private suspend fun handleHello(p: PeerRuntime, o: JSONObject) {
        if (p.nodeId.isBlank()) p.nodeId = o.optString("nid").take(32)
        if (p.name.isBlank()) p.name = o.optString("name").take(40)
        val have = o.optJSONArray("have")
        if (have != null) for (i in 0 until minOf(have.length(), 500)) p.have.add(have.getString(i).take(64))
        p.helloReceived = true
        publish()
        pushTo(p)
    }

    private suspend fun handleMsg(p: PeerRuntime, o: JSONObject) {
        val t = now()
        val env = Envelope.fromJson(o.getJSONObject("e"))
        env.validate(t)?.let { reject(it); return }
        val pub = Crypto.b64d(env.pubKey)
        if (pub.size != 32 || Crypto.nodeIdOf(pub) != env.senderId) { reject("sender id does not match key"); return }
        if (!Crypto.verify(pub, env.signedBytes(), Crypto.b64d(env.sig))) { reject("bad signature"); return }

        p.have.add(env.id)
        if (store.exists(env.id)) {
            bump { it.copy(duplicatesDropped = it.duplicatesDropped + 1) }
            sendHopAck(p, env.id)
            return
        }

        var text: String? = null
        var lat: Double? = null
        var lon: Double? = null
        if (!env.sealed) {
            val b = PlainBody.parse(env.body)
            text = b.text; lat = b.lat; lon = b.lon
        }
        val entity = MessageEntity(
            messageId = env.id, senderId = env.senderId, senderName = env.senderName, type = env.type,
            text = text, timestamp = env.timestamp, latitude = lat, longitude = lon, priority = env.priority,
            ttl = env.ttl, hopCount = env.hop, origin = Origin.RECEIVED, status = Status.PENDING,
            isSealed = env.sealed, signatureValid = true, envelopeJson = env.toJson().toString(), receivedAt = t
        )
        if (!store.insertIfNew(entity)) {
            bump { it.copy(duplicatesDropped = it.duplicatesDropped + 1) }
            sendHopAck(p, env.id)
            return
        }
        records[p.nodeId]?.let { it.received++ }
        bump { it.copy(messagesReceived = it.messagesReceived + 1) }
        store.log(RelayLogEntity(messageId = env.id, peerId = p.nodeId, peerName = p.name, direction = "IN", success = true,
            detail = "hop ${env.hop}, ttl ${env.ttl}", timestamp = t))
        sendHopAck(p, env.id)
        publish()
        pushToAll()            // forward to everybody else who lacks it (the sender already "has" it)
        onMessageStored?.invoke()
    }

    private suspend fun handleHopAck(p: PeerRuntime, o: JSONObject) {
        val id = o.getString("id")
        p.have.add(id)
        if (p.awaitingAck.remove(id)) {
            store.hopAcked(id)
            records[p.nodeId]?.let { it.sent++ }
            bump { it.copy(messagesForwarded = it.messagesForwarded + 1) }
            store.log(RelayLogEntity(messageId = id, peerId = p.nodeId, peerName = p.name, direction = "HOP_ACK", success = true,
                detail = "stored by neighbour", timestamp = now()))
            publish()
        }
    }

    private suspend fun handleGatewayAck(p: PeerRuntime, o: JSONObject) {
        processAck(o.getString("id"), o.optString("st", "RECEIVED").take(30), o.optString("sig", ""), o.optInt("ttl", 0), p.endpointId)
    }

    /** Called by the gateway sync with acknowledgements returned by the backend. */
    fun onGatewayAcks(acks: List<AckInfo>) = post {
        acks.forEach { processAck(it.id, it.status, it.sig, ACK_TTL, null) }
    }

    private suspend fun processAck(id: String, status: String, sig: String?, ttl: Int, source: String?) {
        val key = Crypto.parseResponderKey(settings.value.responderKey)
        var verified = false
        if (key != null) {
            val ok = try {
                Crypto.verify(key.signingKey, Crypto.ackBytes(id, status), Crypto.b64d(sig ?: ""))
            } catch (e: Exception) { false }
            if (!ok) { reject("bad responder ack"); return }
            verified = true
        }
        if (store.get(id) == null) return
        if (!store.applyAck(id, status, verified, sig)) return
        bump { it.copy(acksSeen = it.acksSeen + 1) }
        store.log(RelayLogEntity(messageId = id, peerId = source ?: "gateway", peerName = source?.let { peers[it]?.name } ?: "gateway",
            direction = "GATEWAY_ACK", success = true, detail = status + if (verified) " (verified)" else " (unverified)", timestamp = now()))
        if (ttl > 1) {
            for (q in peers.values) {
                if (q.state == PeerState.CONNECTED && q.helloReceived && q.endpointId != source) {
                    sendAck(q, id, status, sig, ttl - 1)
                }
            }
        }
    }

    // ---- pushing ----------------------------------------------------------------------------------------------------

    private suspend fun pushToAll() {
        for (p in peers.values.toList()) pushTo(p)
    }

    private suspend fun pushTo(p: PeerRuntime) {
        if (p.state != PeerState.CONNECTED || !p.helloReceived) return
        val candidates = store.forwardCandidates(now() - MAX_AGE_MS, 100)
        for (m in candidates) {
            if (m.messageId in p.have) continue
            sendMessage(p, m)
        }
        // Responder acks for messages this neighbour holds (store-carry-forward for acks too).
        if (p.have.isNotEmpty()) {
            for (m in store.ackedAmong(p.have.toList())) {
                if (p.ackSent.add(m.messageId)) sendAck(p, m.messageId, m.responderStatus ?: "RECEIVED", m.ackSig, ACK_TTL)
            }
        }
    }

    private suspend fun sendMessage(p: PeerRuntime, m: MessageEntity) {
        val env = try { Envelope.fromJson(JSONObject(m.envelopeJson)) } catch (e: Exception) { return }
        val me = PathHop(identity.nodeId, settings.value.displayName, now())
        val out = env.copy(ttl = m.ttl - 1, hop = m.hopCount + 1, path = (env.path + me).takeLast(16))
        val frame = JSONObject().put("k", "msg").put("e", out.toJson())
        val pid = sendFrame(p, frame, m.messageId)
        if (pid == null) {
            store.log(RelayLogEntity(messageId = m.messageId, peerId = p.nodeId, peerName = p.name, direction = "OUT",
                success = false, detail = "could not send (too large or transport stopped)", timestamp = now()))
            return
        }
        p.have.add(m.messageId)          // optimistic; removed again if the transfer fails
        p.awaitingAck.add(m.messageId)
        store.log(RelayLogEntity(messageId = m.messageId, peerId = p.nodeId, peerName = p.name, direction = "OUT", success = true,
            detail = "sent with ttl ${out.ttl}, hop ${out.hop}", timestamp = now()))
    }

    private fun sendHopAck(p: PeerRuntime, id: String) {
        sendFrame(p, JSONObject().put("k", "hack").put("id", id), null)
    }

    private fun sendAck(p: PeerRuntime, id: String, status: String, sig: String?, ttl: Int) {
        p.ackSent.add(id)
        sendFrame(p, JSONObject().put("k", "gack").put("id", id).put("st", status).put("sig", sig ?: "").put("ttl", ttl), null)
    }

    private fun sendFrame(p: PeerRuntime, frame: JSONObject, messageId: String?): Long? {
        val pid = transport.send(p.endpointId, frame.toString().toByteArray(Charsets.UTF_8))
        if (pid != null && messageId != null) pendingSends[pid] = messageId to p.endpointId
        return pid
    }

    // ---- housekeeping ------------------------------------------------------------------------------------------------------

    private suspend fun sweep() {
        store.failExpired(now() - MAX_AGE_MS)
        pushToAll()   // retries transfers that failed earlier
    }

    private fun touch(p: PeerRuntime) {
        if (p.nodeId.isNotBlank()) records.getOrPut(p.nodeId) { PeerRecord(p.nodeId) }.lastSeen = now()
    }

    /** Simple flood protection: at most 200 frames per peer per minute. */
    private fun allowFrame(p: PeerRuntime): Boolean {
        val t = now()
        if (t - p.windowStart > 60_000) { p.windowStart = t; p.windowCount = 0 }
        p.windowCount++
        if (p.windowCount > MAX_FRAMES_PER_MINUTE) { reject("rate limit"); return false }
        return true
    }

    private fun reject(reason: String) {
        Log.w(TAG, "rejected: $reason")
        bump { it.copy(rejectedInvalid = it.rejectedInvalid + 1) }
    }

    private fun bump(change: (MeshStats) -> MeshStats) = _stats.update(change)

    private fun publish() {
        fun rank(s: PeerState) = when (s) {
            PeerState.CONNECTED -> 0; PeerState.CONNECTING -> 1; PeerState.DISCOVERED -> 2; PeerState.DISCONNECTED -> 3
        }
        val list = records.values.map { r ->
            val states = peers.values.filter { it.nodeId == r.nodeId }.map { it.state }
            val best = states.minByOrNull { rank(it) } ?: PeerState.DISCONNECTED
            if (r.name.isBlank()) r.name = peers.values.firstOrNull { it.nodeId == r.nodeId }?.name ?: ""
            PeerInfo(r.nodeId, r.name, best, r.lastSeen, r.sent, r.received)
        }.sortedWith(compareBy<PeerInfo> { rank(it.state) }.thenByDescending { it.lastSeen })
        _peerList.value = list
    }

    companion object {
        private const val TAG = "MeshEngine"
        const val MAX_AGE_MS = 48L * 3600 * 1000
        const val ACK_TTL = 12
        const val SWEEP_INTERVAL_MS = 30_000L
        const val MAX_FRAMES_PER_MINUTE = 200
    }
}
