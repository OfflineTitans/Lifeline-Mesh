package com.offlinetitans.lifeline.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.PeerState
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.SystemStatus
import kotlinx.coroutines.delay
import com.offlinetitans.lifeline.ui.components.Chip
import com.offlinetitans.lifeline.ui.components.MessageCard
import com.offlinetitans.lifeline.ui.theme.Brand

@Composable
fun HomeScreen(
    vm: MainViewModel,
    meshPermissionsOk: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenMessage: (String) -> Unit,
    onOpenHistory: () -> Unit
) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    val peers by vm.peers.collectAsStateWithLifecycle()
    val running by vm.meshRunning.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val transport by vm.transportStatus.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val sys by produceState(initialValue = SystemStatus.read(ctx)) {
        while (true) {
            value = SystemStatus.read(ctx)
            delay(3_000)
        }
    }
    var description by remember { mutableStateOf("") }

    val connected = peers.count { it.state == PeerState.CONNECTED }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // ---- status card ----
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Offline mesh", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            when {
                                !running -> "Mesh is OFF"
                                connected > 0 -> "$connected device(s) connected"
                                else -> "Searching for nearby devices…"
                            },
                            fontSize = 14.sp
                        )
                    }
                    Switch(checked = running, onCheckedChange = { vm.setMeshEnabled(it) }, enabled = meshPermissionsOk)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip(if (running) "MESH ON" else "MESH OFF", if (running) Brand.Safe else Brand.Offline)
                    Chip(if (online) "NETWORK: ONLINE" else "NETWORK: OFFLINE", if (online) Brand.Safe else Brand.High)
                }
                if (settings.allowedPeers.isNotBlank()) Chip("TEST FILTER ACTIVE: only chosen node IDs", Brand.High)
                if (!sys.bluetoothOn) WarningRow("Bluetooth is OFF: nearby phones cannot connect.", "Open Bluetooth settings") {
                    ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                if (!sys.locationOn) WarningRow("Location is OFF: Android 11/12 need it to find nearby phones, and GPS tags need it.", "Open Location settings") {
                    ctx.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                transport.error?.let { Text("⚠ $it", color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
                if (!meshPermissionsOk) {
                    Text("Nearby/Bluetooth permissions are missing, so devices cannot connect. SOS can still be created and stored.", fontSize = 13.sp)
                    Button(onClick = onRequestPermissions) { Text("Grant permissions") }
                }
            }
        }

        // ---- SOS ----
        OutlinedTextField(
            value = description,
            onValueChange = { description = it.take(280) },
            label = { Text("Optional description (what, how many people…)") },
            modifier = Modifier.fillMaxWidth(),
            maxLines = 3
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Button(
                onClick = { vm.send(MessageType.SOS, description); description = "" },
                modifier = Modifier.size(190.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Brand.Critical, contentColor = androidx.compose.ui.graphics.Color.White)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("SOS", fontSize = 48.sp, fontWeight = FontWeight.Black)
                    Text("tap to send", fontSize = 13.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickButton("🩺 Medical", Brand.Critical, Modifier.weight(1f)) { vm.send(MessageType.MEDICAL, description); description = "" }
            QuickButton("🚁 Need rescue", Brand.High, Modifier.weight(1f)) { vm.send(MessageType.RESCUE, description); description = "" }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickButton("💧 Food & water", Brand.Normal, Modifier.weight(1f), dark = true) { vm.send(MessageType.FOOD_WATER, description); description = "" }
            QuickButton("✅ I'm safe", Brand.Safe, Modifier.weight(1f)) { vm.send(MessageType.SAFE, description); description = "" }
        }
        Text("Location is attached automatically when GPS is available. Messages work without it.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // ---- recent ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recent messages", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onOpenHistory) { Text("See all") }
        }
        if (messages.isEmpty()) {
            Text("No messages yet.", fontSize = 14.sp)
        } else {
            messages.take(5).forEach { MessageCard(it, onClick = { onOpenMessage(it.messageId) }) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun QuickButton(label: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier, dark: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(64.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = if (dark) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White
        )
    ) { Text(label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun WarningRow(text: String, action: String, onClick: () -> Unit) {
    Column {
        Text("⚠ $text", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        TextButton(onClick = onClick) { Text(action) }
    }
}
