package com.offlinetitans.lifeline.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.offlinetitans.lifeline.Graph
import com.offlinetitans.lifeline.background.MeshService
import com.offlinetitans.lifeline.database.MessageEntity
import com.offlinetitans.lifeline.database.RelayLogEntity
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.models.PeerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val messages = Graph.repo.messages.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val peers = Graph.engine.peerList
    val stats = Graph.engine.stats
    val transportStatus = Graph.engine.transportStatus
    val meshRunning = Graph.engine.running
    val online = Graph.network.online
    val syncState = Graph.gateway.state
    val settings = Graph.settings.state
    val crypto = Graph.crypto

    /** One-shot UI messages (snackbar). */
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 8)

    fun send(type: MessageType, text: String?) {
        viewModelScope.launch {
            try {
                Graph.engine.createMessage(type, text, attachLocation = true)
                val connected = peers.value.count { it.state == PeerState.CONNECTED }
                toasts.emit(
                    if (connected > 0) "${type.label} created and sent to $connected nearby device(s)"
                    else "${type.label} saved. It will be relayed as soon as a device is nearby."
                )
            } catch (e: Exception) {
                toasts.emit("Could not create message: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    fun resend(m: MessageEntity) {
        viewModelScope.launch {
            try {
                Graph.engine.resend(m)
                toasts.emit("Created a fresh copy of the message")
            } catch (e: Exception) {
                toasts.emit("Could not resend: ${e.message}")
            }
        }
    }

    fun message(id: String): Flow<MessageEntity?> = Graph.repo.observe(id)
    fun relayLog(id: String): Flow<List<RelayLogEntity>> = Graph.repo.relayLog(id)

    fun setMeshEnabled(enabled: Boolean) {
        Graph.settings.update { it.copy(meshEnabled = enabled) }
        val ctx = getApplication<Application>()
        if (enabled) MeshService.start(ctx) else MeshService.stop(ctx)
    }

    fun syncNow() {
        viewModelScope.launch { Graph.gateway.syncOnce() }
    }

    fun clearHistory() {
        viewModelScope.launch { Graph.repo.clearAll(); toasts.emit("Message history cleared") }
    }
}
