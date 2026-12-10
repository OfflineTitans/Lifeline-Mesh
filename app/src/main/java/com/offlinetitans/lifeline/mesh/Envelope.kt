package com.offlinetitans.lifeline.mesh

import org.json.JSONArray
import org.json.JSONObject

data class PathHop(val nodeId: String, val name: String, val ts: Long)

/**
 * The signed unit that travels through the mesh.
 *
 * Immutable and signed:   id, senderId, senderName, type, priority, timestamp, sealed, body
 * Mutable per hop (NOT signed): ttl, hop, path  (they must change while relaying)
 *
 * `body` is either the plain JSON {"t":text,"la":lat,"lo":lon} or, when sealed, base64 of a sealed box
 * readable only by the responder backend.
 */
data class Envelope(
    val id: String,
    val senderId: String,
    val senderName: String,
    val type: String,
    val priority: Int,
    val timestamp: Long,
    val ttl: Int,
    val hop: Int,
    val sealed: Boolean,
    val body: String,
    val pubKey: String,
    val sig: String,
    val path: List<PathHop>
) {
    /** Canonical bytes covered by the signature. Same algorithm is implemented in backend/lib.js. */
    fun signedBytes(): ByteArray {
        val fields = listOf("LLM1", id, senderId, senderName, type, priority.toString(), timestamp.toString(), sealed.toString(), body)
        return fields.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("sid", senderId); put("sn", senderName); put("ty", type)
        put("pr", priority); put("ts", timestamp); put("ttl", ttl); put("hop", hop)
        put("sl", sealed); put("b", body); put("pk", pubKey); put("sig", sig)
        put("path", JSONArray().also { arr ->
            path.forEach { arr.put(JSONObject().put("n", it.nodeId).put("nm", it.name).put("t", it.ts)) }
        })
    }

    /** @return null if the envelope is acceptable, otherwise the reason it must be rejected. */
    fun validate(now: Long): String? = when {
        id.length !in 8..40 -> "bad id"
        senderName.length > 40 -> "name too long"
        body.length > 6000 -> "body too large"
        ttl !in 0..MAX_TTL -> "ttl out of range"
        hop !in 0..64 -> "hop out of range"
        priority !in 0..3 -> "bad priority"
        path.size > 16 -> "path too long"
        timestamp > now + 24L * 3600 * 1000 -> "timestamp in the future"
        else -> null
    }

    companion object {
        const val MAX_TTL = 16

        fun fromJson(o: JSONObject): Envelope {
            val arr = o.optJSONArray("path") ?: JSONArray()
            val hops = (0 until minOf(arr.length(), 32)).map {
                val h = arr.getJSONObject(it)
                PathHop(h.getString("n"), h.optString("nm", ""), h.optLong("t", 0))
            }
            return Envelope(
                id = o.getString("id"), senderId = o.getString("sid"), senderName = o.optString("sn", ""),
                type = o.getString("ty"), priority = o.getInt("pr"), timestamp = o.getLong("ts"),
                ttl = o.getInt("ttl"), hop = o.getInt("hop"), sealed = o.getBoolean("sl"),
                body = o.getString("b"), pubKey = o.getString("pk"), sig = o.getString("sig"), path = hops
            )
        }

        fun plainBody(text: String?, lat: Double?, lon: Double?): String = JSONObject().apply {
            if (text != null) put("t", text)
            if (lat != null && lon != null) { put("la", lat); put("lo", lon) }
        }.toString()
    }
}

data class PlainBody(val text: String?, val lat: Double?, val lon: Double?) {
    companion object {
        fun parse(json: String): PlainBody {
            val o = JSONObject(json)
            val text = if (o.has("t")) o.getString("t").take(500) else null
            val hasLoc = o.has("la") && o.has("lo")
            return PlainBody(
                text,
                if (hasLoc) o.getDouble("la").takeIf { it in -90.0..90.0 } else null,
                if (hasLoc) o.getDouble("lo").takeIf { it in -180.0..180.0 } else null
            )
        }
    }
}
