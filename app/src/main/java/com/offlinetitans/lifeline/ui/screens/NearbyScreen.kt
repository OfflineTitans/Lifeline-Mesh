package com.offlinetitans.lifeline.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.models.PeerState
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.components.Chip
import com.offlinetitans.lifeline.ui.components.relativeTime
import com.offlinetitans.lifeline.ui.theme.Brand

@Composable
fun NearbyScreen(vm: MainViewModel) {
    val peers by vm.peers.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val transport by vm.transportStatus.collectAsStateWithLifecycle()
    val running by vm.meshRunning.collectAsStateWithLifecycle()

    LazyColumn(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Relay activity", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(if (running) "MESH ON" else "MESH OFF", if (running) Brand.Safe else Brand.Offline)
                        Chip(if (transport.advertising) "visible" else "not visible", if (transport.advertising) Brand.Safe else Brand.Offline)
                        Chip(if (transport.discovering) "scanning" else "not scanning", if (transport.discovering) Brand.Safe else Brand.Offline)
                    }
                    Text("Received from mesh: ${stats.messagesReceived}   ·   Forwarded (confirmed): ${stats.messagesForwarded}", fontSize = 14.sp)
                    Text("Duplicates dropped: ${stats.duplicatesDropped}   ·   Rejected (invalid/forged): ${stats.rejectedInvalid}", fontSize = 14.sp)
                    Text("Responder acks seen: ${stats.acksSeen}", fontSize = 14.sp)
                    transport.error?.let { Text("⚠ $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                }
            }
        }
        item { Text("Nearby devices", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        if (peers.isEmpty()) {
            item {
                Text(
                    if (running) "No devices seen yet. Make sure the other phone runs the app with the mesh ON, Bluetooth and Location are enabled, and it is within a few metres."
                    else "Turn the mesh ON on the Home screen to look for devices.",
                    fontSize = 14.sp
                )
            }
        }
        items(peers, key = { it.nodeId }) { p ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name.ifBlank { "Unknown" }, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        val (label, color) = when (p.state) {
                            PeerState.CONNECTED -> "Connected" to Brand.Safe
                            PeerState.CONNECTING -> "Connecting…" to Brand.Normal
                            PeerState.DISCOVERED -> "In range" to Brand.High
                            PeerState.DISCONNECTED -> "Disconnected" to Brand.Offline
                        }
                        Chip(label, color)
                    }
                    Text("ID ${p.nodeId}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Last seen ${relativeTime(p.lastSeen)}", fontSize = 13.sp)
                    Text("Messages: ${p.sentToPeer} sent to it (confirmed) · ${p.receivedFromPeer} received from it", fontSize = 13.sp)
                }
            }
        }
    }
}
