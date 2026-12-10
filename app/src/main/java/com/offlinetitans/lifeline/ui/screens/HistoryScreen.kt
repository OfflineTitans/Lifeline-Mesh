package com.offlinetitans.lifeline.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.models.Origin
import com.offlinetitans.lifeline.models.Status
import com.offlinetitans.lifeline.ui.MainViewModel
import com.offlinetitans.lifeline.ui.components.MessageCard

private enum class HistoryFilter(val label: String, val test: (MessageEntity) -> Boolean) {
    ALL("All", { true }),
    SENT("Sent", { it.origin == Origin.LOCAL }),
    RECEIVED("Received", { it.origin == Origin.RECEIVED }),
    RELAYED("Relayed", { it.relayedCount > 0 }),
    PENDING("Pending", { it.status == Status.PENDING }),
    DELIVERED("Delivered", { it.gatewayAcked }),
    FAILED("Failed", { it.status == Status.FAILED })
}

@Composable
fun HistoryScreen(vm: MainViewModel, onOpenMessage: (String) -> Unit) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf(HistoryFilter.ALL) }
    val shown = messages.filter(filter.test)

    Column(Modifier.padding(top = 8.dp)) {
        LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(HistoryFilter.values().toList()) { f ->
                FilterChip(selected = f == filter, onClick = { filter = f }, label = { Text("${f.label} (${messages.count(f.test)})") })
            }
        }
        if (shown.isEmpty()) {
            Text("Nothing here yet.", modifier = Modifier.padding(16.dp))
        }
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.messageId }) { m -> MessageCard(m, onClick = { onOpenMessage(m.messageId) }) }
        }
    }
}
