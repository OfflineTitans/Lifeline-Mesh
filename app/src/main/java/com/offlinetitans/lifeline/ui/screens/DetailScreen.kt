package com.offlinetitans.lifeline.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.mesh.Envelope
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.Origin
import com.offlinetitans.lifeline.models.Priority
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.components.Chip
import com.offlinetitans.lifeline.ui.components.formatTime
import com.offlinetitans.lifeline.ui.components.statusColor
import com.offlinetitans.lifeline.ui.components.statusLabel
import com.offlinetitans.lifeline.ui.theme.Brand
import com.offlinetitans.lifeline.ui.theme.priorityColor
import org.json.JSONObject

/** Message details + the "journey": which devices carried the message and what each hop confirmed. */
@Composable
fun DetailScreen(vm: MainViewModel, id: String) {
    val msgFlow = remember(id) { vm.message(id) }
    val logFlow = remember(id) { vm.relayLog(id) }
    val m by msgFlow.collectAsStateWithLifecycle(initialValue = null)
    val log by logFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val msg = m
    if (msg == null) {
        Text("Message not found.", Modifier.padding(16.dp))
        return
    }
    val type = MessageType.from(msg.type)
    val path = remember(msg.envelopeJson) {
        try { Envelope.fromJson(JSONObject(msg.envelopeJson)).path } catch (e: Exception) { emptyList() }
    }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${type.emoji} ${type.label}", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(Priority.label(msg.priority), priorityColor(msg.priority))
            Chip(statusLabel(msg), statusColor(msg.status))
            Chip(if (msg.origin == Origin.LOCAL) "Created here" else "Received", Brand.Offline)
        }
        Text(
            msg.text ?: if (msg.isSealed) "🔒 Text and location are encrypted for responders. Relay phones cannot read them." else "(no description)",
            fontSize = 16.sp
        )
        Field("From", "${msg.senderName} (${msg.senderId})")
        Field("Created", formatTime(msg.timestamp))
        Field("Message ID", msg.messageId)
        Field("Hops travelled", "${msg.hopCount}")
        Field("TTL left", "${msg.ttl}")
        Field("Location", if (msg.latitude != null) "%.5f, %.5f".format(msg.latitude, msg.longitude) else "not available")
        Field("Signature", if (msg.signatureValid) "valid (Ed25519)" else "INVALID")
        Field("Encryption", if (msg.isSealed) "sealed for responders (X25519 + ChaCha20-Poly1305)" else "not encrypted (open mesh mode)")
        Field("Forwarded to", "${msg.relayedCount} neighbour(s) confirmed")
        Field("Responder", when {
            !msg.gatewayAcked -> "not acknowledged yet"
            msg.ackVerified -> "${msg.responderStatus} (signature verified)"
            else -> "${msg.responderStatus} (unverified)"
        })

        Text("Message journey", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
        val steps = buildList {
            path.forEachIndexed { i, h ->
                add((if (i == 0) "📱 Origin: " else "↪ Relayed by: ") + h.name.ifBlank { h.nodeId } + "  (" + formatTime(h.ts) + ")")
            }
            if (msg.origin == Origin.LOCAL) add("📱 Origin: this device")
            else add("📍 Stored on this device")
        }
        steps.forEach { Text(it, fontSize = 14.sp) }

        Text("Relay log (this device)", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
        if (log.isEmpty()) Text("No relay activity yet.", fontSize = 14.sp)
        log.forEach { e ->
            val arrow = when (e.direction) {
                "OUT" -> "→ sent to"
                "IN" -> "← received from"
                "HOP_ACK" -> "✔ confirmed by"
                else -> "★ responder ack via"
            }
            Text(
                "${formatTime(e.timestamp)}  $arrow ${e.peerName}" + (e.detail?.let { " · $it" } ?: "") + if (e.success) "" else "  ✖ FAILED",
                fontSize = 13.sp,
                color = if (e.success) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
            )
        }

        if (msg.status == Status.FAILED && msg.origin == Origin.LOCAL) {
            Button(onClick = { vm.resend(msg) }, Modifier.fillMaxWidth()) { Text("Send a fresh copy") }
        }
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 15.sp)
    }
}
