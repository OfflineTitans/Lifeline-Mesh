package com.offlinetitans.lifeline.testutil

import com.google.crypto.tink.subtle.Ed25519Sign
import com.offlinetitans.lifeline.communication.MeshTransport
import com.offlinetitans.lifeline.communication.TransportListener
import com.offlinetitans.lifeline.data.AppSettings
import com.offlinetitans.lifeline.data.SettingsSource
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.database.RelayLogEntity
import com.offlinetitans.lifeline.mesh.Envelope
import com.offlinetitans.lifeline.mesh.GeoFix
import com.offlinetitans.lifeline.mesh.Identity
import com.offlinetitans.lifeline.mesh.LocationSource
import com.offlinetitans.lifeline.mesh.MeshEngine
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.repository.MessageStore
import com.offlinetitans.lifeline.security.Crypto
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/*
 * Test doubles. IMPORTANT: these replace only the RADIO (FakeTransport) and the DATABASE (InMemoryMessageStore).
 * The MeshEngine, Envelope, signature and encryption code under test is the real production code.
 * They prove the mesh LOGIC; they do NOT prove that Nearby Connections works on real phones.
 */

class TestClock(var t: Long = 1_800_000_000_000L) {
    fun now(): Long = t
    fun advance(ms: Long) { t += ms }
}

/**
 * Software identity (no Android Keystore) with the same crypto as the app.
 * Pass (privateSeed, publicKey) to reproduce a fixed identity from the shared test vectors.
 */
class SoftIdentity(privateSeed: ByteArray? = null, publicKey: ByteArray? = null) : Identity {
    private val seed: ByteArray
    private val pub: ByteArray

    init {
        if (privateSeed != null && publicKey != null) {
            seed = privateSeed; pub = publicKey
        } else {
            val kp = Ed25519Sign.KeyPair.newKeyPair()
            seed = kp.privateKey; pub = kp.publicKey
        }
    }

    override val nodeId: String = Crypto.nodeIdOf(pub)
    override val publicKeyB64: String = Crypto.b64(pub)
    override fun sign(data: ByteArray): ByteArray = Ed25519Sign(seed).sign(data)
    override fun seal(responderEncryptionKey: ByteArray, plaintext: ByteArray): ByteArray = Crypto.seal(responderEncryptionKey, plaintext)
}

class TestSettings(override var value: AppSettings) : SettingsSource

object FixedLocation : LocationSource {
    override suspend fun current(): GeoFix? = GeoFix(26.7606, 83.3732)
}

class InMemoryMessageStore : MessageStore {
    private val lock = Any()
    private val map = LinkedHashMap<String, MessageEntity>()
    val relayLog = CopyOnWriteArrayList<RelayLogEntity>()

    fun all(): List<MessageEntity> = synchronized(lock) { map.values.toList() }

    override suspend fun get(id: String) = synchronized(lock) { map[id] }
    override suspend fun exists(id: String) = synchronized(lock) { map.containsKey(id) }
    override suspend fun insertIfNew(m: MessageEntity): Boolean = synchronized(lock) {
        if (map.containsKey(m.messageId)) false else { map[m.messageId] = m; true }
    }
    // The next queries mirror the SQL in MessageDao exactly (ordering, filters, limits).
    override suspend fun recentIds(since: Long, limit: Int) = synchronized(lock) {
        map.values.filter { it.timestamp > since }
            .sortedWith(compareByDescending<MessageEntity> { it.priority }.thenByDescending { it.timestamp })
            .take(limit).map { it.messageId }
    }
    override suspend fun forwardCandidates(since: Long, limit: Int) = synchronized(lock) {
        map.values.filter { it.timestamp > since && it.ttl > 0 && it.signatureValid && !(it.gatewayAcked && it.ackVerified) }
            .sortedWith(compareByDescending<MessageEntity> { it.priority }.thenByDescending { it.timestamp })
            .take(limit)
    }
    override suspend fun ackedAmong(ids: List<String>) = synchronized(lock) {
        map.values.filter { it.gatewayAcked && it.messageId in ids }
    }
    override suspend fun hopAcked(id: String) = synchronized(lock) {
        map[id]?.let { map[id] = it.copy(relayedCount = it.relayedCount + 1, status = if (it.status == Status.PENDING) Status.SENT else it.status) }
        Unit
    }
    override suspend fun failExpired(before: Long) = synchronized(lock) {
        for ((k, v) in map.entries.toList()) {
            if (v.origin == "LOCAL" && v.status == Status.PENDING && v.timestamp < before) map[k] = v.copy(status = Status.FAILED)
        }
    }
    override suspend fun applyAck(id: String, status: String, verified: Boolean, sig: String?): Boolean = synchronized(lock) {
        val m = map[id] ?: return@synchronized false
        val newVerified = verified || m.ackVerified
        if (m.gatewayAcked && m.responderStatus == status && m.ackVerified == newVerified) return@synchronized false
        map[id] = m.copy(gatewayAcked = true, ackVerified = newVerified, responderStatus = status, ackSig = sig, status = Status.DELIVERED)
        true
    }
    override suspend fun pendingUpload(limit: Int) = synchronized(lock) {
        map.values.filter { !it.uploaded && it.signatureValid }.sortedWith(compareByDescending<MessageEntity> { it.priority }.thenBy { it.timestamp }).take(limit)
    }
    override suspend fun uploadedIds(since: Long, limit: Int) = synchronized(lock) {
        map.values.filter { it.uploaded && it.timestamp > since }.take(limit).map { it.messageId }
    }
    override suspend fun markUploaded(ids: List<String>) = synchronized(lock) {
        for (id in ids) map[id]?.let { map[id] = it.copy(uploaded = true) }
        Unit
    }
    override suspend fun log(e: RelayLogEntity) { relayLog.add(e) }
}

class FakeNetwork {
    data class Frame(val from: String, val to: String, val kind: String, val messageId: String?, val priority: Int?)

    val transports = ConcurrentHashMap<String, FakeTransport>()
    private val links = ConcurrentHashMap.newKeySet<Pair<String, String>>()
    val frames = CopyOnWriteArrayList<Frame>()
    val frameCount = AtomicInteger()
    @Volatile var dropFrames = false

    fun isLinked(a: String, b: String) = links.contains(a to b)

    fun link(a: String, b: String) {
        links.add(a to b); links.add(b to a)
        val ta = transports.getValue(a)
        val tb = transports.getValue(b)
        ta.listener?.let { it.onDiscovered(b, b, tb.displayName); it.onConnecting(b); it.onConnected(b) }
        tb.listener?.let { it.onDiscovered(a, a, ta.displayName); it.onConnecting(a); it.onConnected(a) }
    }

    fun unlink(a: String, b: String) {
        val r1 = links.remove(a to b)
        val r2 = links.remove(b to a)
        if (r1 || r2) {
            transports[a]?.listener?.onDisconnected(b)
            transports[b]?.listener?.onDisconnected(a)
        }
    }

    fun deliver(from: FakeTransport, to: String, bytes: ByteArray, payloadId: Long) {
        val target = transports[to]
        if (!links.contains(from.nodeId to to) || target == null || dropFrames) {
            from.listener?.onSendResult(to, payloadId, false)
            return
        }
        record(from.nodeId, to, bytes)
        target.listener?.onBytes(from.nodeId, bytes)
        from.listener?.onSendResult(to, payloadId, true)
    }

    /** Delivers raw bytes as if `fromEndpoint` had sent them (forged / malformed frame tests). */
    fun inject(to: String, fromEndpoint: String, bytes: ByteArray) {
        transports[to]?.listener?.onBytes(fromEndpoint, bytes)
    }

    private fun record(from: String, to: String, bytes: ByteArray) {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        val kind = o.optString("k")
        val e = o.optJSONObject("e")
        frames.add(Frame(from, to, kind, e?.optString("id") ?: o.optString("id").ifEmpty { null }, e?.optInt("pr")))
        frameCount.incrementAndGet()
    }
}

class FakeTransport(private val network: FakeNetwork, val nodeId: String, val displayName: String) : MeshTransport {
    @Volatile override var listener: TransportListener? = null
    private val _status = MutableStateFlow(com.offlinetitans.lifeline.models.TransportStatus())
    override val status: StateFlow<com.offlinetitans.lifeline.models.TransportStatus> = _status
    @Volatile private var started = false
    private val payloadIds = AtomicLong(1)

    override fun start(nodeId: String, displayName: String) { started = true }
    override fun stop() { started = false }
    override fun send(endpointId: String, bytes: ByteArray): Long? {
        if (!started) return null
        val id = payloadIds.getAndIncrement()
        network.deliver(this, endpointId, bytes, id)
        return id
    }
    override fun disconnect(endpointId: String) { network.unlink(nodeId, endpointId) }
}

class TestNode(
    val network: FakeNetwork,
    val name: String,
    val clock: TestClock,
    responderKeyB64: String = "",
    ttl: Int = 8
) {
    val identity = SoftIdentity()
    val id: String get() = identity.nodeId
    val store = InMemoryMessageStore()
    val settings = TestSettings(AppSettings(displayName = name, defaultTtl = ttl, responderKey = responderKeyB64))
    val transport = FakeTransport(network, identity.nodeId, name)
    val engine = MeshEngine(store, identity, settings, FixedLocation, transport, clock::now)

    init {
        network.transports[identity.nodeId] = transport
        engine.start()
    }
}

/** Waits until no frame has been exchanged for three consecutive rounds (all engines idle). */
suspend fun settle(network: FakeNetwork, nodes: List<TestNode>) {
    var stable = 0
    var last = -1
    repeat(300) {
        nodes.forEach { it.engine.flush() }
        delay(10)
        nodes.forEach { it.engine.flush() }
        val c = network.frameCount.get()
        if (c == last) {
            stable++
            if (stable >= 3) return
        } else {
            stable = 0
            last = c
        }
    }
    error("mesh did not settle")
}

/** Builds a correctly signed envelope from an arbitrary identity (to inject third-party / forged traffic). */
fun signedEnvelope(
    who: SoftIdentity,
    clock: TestClock,
    text: String = "injected",
    type: String = "SOS",
    priority: Int = 3,
    ttl: Int = 8,
    hop: Int = 0,
    name: String = "Injector"
): Envelope {
    val unsigned = Envelope(
        id = java.util.UUID.randomUUID().toString(), senderId = who.nodeId, senderName = name, type = type,
        priority = priority, timestamp = clock.now(), ttl = ttl, hop = hop, sealed = false,
        body = Envelope.plainBody(text, 1.5, 2.5), pubKey = who.publicKeyB64, sig = "", path = emptyList()
    )
    return unsigned.copy(sig = Crypto.b64(who.sign(unsigned.signedBytes())))
}

fun msgFrame(env: Envelope): ByteArray = JSONObject().put("k", "msg").put("e", env.toJson()).toString().toByteArray(Charsets.UTF_8)
