package com.offlinetitans.lifeline.backend

import com.offlinetitans.lifeline.data.SettingsSource
import com.offlinetitans.lifeline.mesh.AckInfo
import com.offlinetitans.lifeline.mesh.MeshEngine
import com.offlinetitans.lifeline.repository.MessageStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class SyncState(val lastAttempt: Long = 0, val lastOk: Long = 0, val message: String = "Not synced yet")

/**
 * Online gateway. When ANY network exists, this phone uploads every signed envelope it holds that the
 * backend has not seen yet (its own and relayed ones), then pulls acknowledgements / responder statuses
 * and floods them back into the mesh. Duplicates are never re-uploaded (the `uploaded` flag) and the
 * backend de-duplicates by message id as well.
 */
class GatewaySync(
    private val repo: MessageStore,
    private val settings: SettingsSource,
    private val engine: MeshEngine
) {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(SyncState())
    val state: StateFlow<SyncState> = _state.asStateFlow()

    suspend fun syncOnce(): SyncState = mutex.withLock {
        val now = System.currentTimeMillis()
        val s = settings.value
        if (s.gatewayUrl.isBlank()) return@withLock publish(SyncState(now, _state.value.lastOk, "No gateway URL configured"))
        try {
            val pending = repo.pendingUpload(50)
            val check = repo.uploadedIds(now - MeshEngine.MAX_AGE_MS, 200)
            if (pending.isEmpty() && check.isEmpty()) {
                return@withLock publish(SyncState(now, now, "Nothing to sync"))
            }
            val body = JSONObject()
                .put("gatewayId", "phone")
                .put("messages", JSONArray(pending.map { JSONObject(it.envelopeJson) }))
                .put("check", JSONArray(check))
            val resp = post(s.gatewayUrl.trimEnd('/') + "/api/messages", s.gatewayKey, body)

            val done = ArrayList<String>()
            resp.optJSONArray("accepted")?.let { a -> for (i in 0 until a.length()) done.add(a.getString(i)) }
            resp.optJSONArray("duplicates")?.let { a -> for (i in 0 until a.length()) done.add(a.getString(i)) }
            resp.optJSONArray("rejected")?.let { a -> for (i in 0 until a.length()) done.add(a.getJSONObject(i).getString("id")) }
            repo.markUploaded(done)

            val acks = ArrayList<AckInfo>()
            resp.optJSONArray("acks")?.let { a ->
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    acks.add(AckInfo(o.getString("id"), o.optString("status", "RECEIVED"), o.optString("sig", "")))
                }
            }
            engine.onGatewayAcks(acks)
            publish(SyncState(now, now, "Uploaded ${pending.size} message(s), ${acks.size} ack(s)"))
        } catch (e: Exception) {
            publish(SyncState(now, _state.value.lastOk, "Sync failed: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    private fun publish(s: SyncState): SyncState {
        _state.value = s
        return s
    }

    private suspend fun post(url: String, key: String, body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8_000
            conn.readTimeout = 10_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            if (key.isNotBlank()) conn.setRequestProperty("x-gateway-key", key)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code ${text.take(120)}")
            JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
