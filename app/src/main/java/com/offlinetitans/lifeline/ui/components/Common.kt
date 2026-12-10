package com.offlinetitans.lifeline.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.Origin
import com.offlinetitans.lifeline.models.Priority
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.ui.theme.Brand
import com.offlinetitans.lifeline.ui.theme.priorityColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatTime(ts: Long): String = SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault()).format(Date(ts))

fun relativeTime(ts: Long): String {
    if (ts <= 0) return "never"
    val s = (System.currentTimeMillis() - ts) / 1000
    return when {
        s < 5 -> "just now"
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}

@Composable
fun Chip(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Text(text, modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp), color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

fun statusColor(status: String): Color = when (status) {
    Status.DELIVERED -> Brand.Safe
    Status.SENT -> Color(0xFF1976D2)
    Status.FAILED -> Brand.Critical
    else -> Brand.High
}

fun statusLabel(m: MessageEntity): String = when {
    m.status == Status.DELIVERED -> "Delivered" + (m.responderStatus?.let { " · $it" } ?: "")
    m.status == Status.SENT -> "Relayed ×${m.relayedCount}"
    m.status == Status.FAILED -> "Failed"
    else -> "Pending"
}

@Composable
fun MessageCard(m: MessageEntity, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val type = MessageType.from(m.type)
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("${type.emoji} ${type.label}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                val body = when {
                    m.text != null -> m.text
                    m.isSealed -> "🔒 Encrypted for responders"
                    else -> "(no description)"
                }
                Text(body, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                Text(
                    (if (m.origin == Origin.LOCAL) "You" else m.senderName) + " · " + formatTime(m.timestamp) +
                        " · hop ${m.hopCount}",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(Priority.label(m.priority), priorityColor(m.priority))
                    Chip(statusLabel(m), statusColor(m.status))
                    if (m.latitude != null) Chip("📍", Brand.Offline)
                }
            }
        }
    }
}
