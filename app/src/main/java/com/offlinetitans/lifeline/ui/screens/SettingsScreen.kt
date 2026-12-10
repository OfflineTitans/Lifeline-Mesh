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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.Graph
import com.offlinetitans.lifeline.security.Crypto
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.components.formatTime

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val sync by vm.syncState.collectAsStateWithLifecycle()
    var name by remember(s.displayName) { mutableStateOf(s.displayName) }
    var ttl by remember(s.defaultTtl) { mutableFloatStateOf(s.defaultTtl.toFloat()) }
    var responderKey by remember(s.responderKey) { mutableStateOf(s.responderKey) }
    var url by remember(s.gatewayUrl) { mutableStateOf(s.gatewayUrl) }
    var gwKey by remember(s.gatewayKey) { mutableStateOf(s.gatewayKey) }
    var round by remember(s.roundLocationWhenOpen) { mutableStateOf(s.roundLocationWhenOpen) }
    var allowed by remember(s.allowedPeers) { mutableStateOf(s.allowedPeers) }
    val keyOk = responderKey.isBlank() || Crypto.parseResponderKey(responderKey) != null

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Identity", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        OutlinedTextField(name, { name = it.take(30) }, label = { Text("Display name (restart mesh to apply)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text("Node ID: ${vm.crypto.nodeId}", fontSize = 13.sp)
        Text("Public key: ${vm.crypto.publicKeyB64}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Text("Relaying", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("Max hops (TTL) for new messages: ${ttl.toInt()}", fontSize = 14.sp)
        Slider(value = ttl, onValueChange = { ttl = it }, valueRange = 1f..16f, steps = 14)

        Text("Security", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        OutlinedTextField(
            responderKey, { responderKey = it.trim() },
            label = { Text("Responder public key (optional)") }, modifier = Modifier.fillMaxWidth(),
            isError = !keyOk,
            supportingText = { Text(if (keyOk) "Paste the key printed by the backend. With a key, text + location are encrypted so relays cannot read them." else "Must be base64 of 64 bytes") }
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Round location (~1 km) when NOT encrypted", Modifier.weight(1f), fontSize = 14.sp)
            Switch(round, { round = it })
        }

        Text("Online gateway", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        OutlinedTextField(url, { url = it.trim() }, label = { Text("Backend URL, e.g. http://192.168.1.10:8080") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(gwKey, { gwKey = it.trim() }, label = { Text("Gateway key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)

        Text("Test topology (optional)", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        OutlinedTextField(
            allowed, { allowed = it },
            label = { Text("Only connect to these node IDs") }, modifier = Modifier.fillMaxWidth(),
            supportingText = { Text("Comma-separated node IDs. Use it to force A-B-C when all phones are in one room (A: B only, B: A,C, C: B only). Empty = normal. Restart the mesh after saving.") }
        )

        Button(
            onClick = {
                Graph.settings.update {
                    it.copy(
                        displayName = name.ifBlank { it.displayName }, defaultTtl = ttl.toInt(),
                        responderKey = if (keyOk) responderKey else it.responderKey,
                        gatewayUrl = url, gatewayKey = gwKey, roundLocationWhenOpen = round, allowedPeers = allowed.trim()
                    )
                }
            },
            enabled = keyOk, modifier = Modifier.fillMaxWidth()
        ) { Text("Save settings") }

        OutlinedButton(onClick = { vm.syncNow() }, Modifier.fillMaxWidth()) { Text("Sync with gateway now") }
        Text(
            "Gateway: ${sync.message}" + if (sync.lastOk > 0) " (last ok ${formatTime(sync.lastOk)})" else "",
            fontSize = 13.sp
        )
        OutlinedButton(onClick = { vm.clearHistory() }, Modifier.fillMaxWidth()) { Text("Clear message history on this phone") }
    }
}
