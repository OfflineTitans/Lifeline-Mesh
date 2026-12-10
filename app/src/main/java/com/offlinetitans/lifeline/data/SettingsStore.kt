package com.offlinetitans.lifeline.data

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val displayName: String,
    val defaultTtl: Int = 8,
    /** Base64 of 64 bytes: X25519 public key (32) + Ed25519 public key (32) printed by the backend. */
    val responderKey: String = "",
    val gatewayUrl: String = "",
    val gatewayKey: String = "",
    val roundLocationWhenOpen: Boolean = false,
    val meshEnabled: Boolean = true,
    /** TEST ONLY: comma-separated node ids this phone is allowed to connect to (empty = everybody). Forces an A-B-C chain even when all phones are in the same room. */
    val allowedPeers: String = ""
)

class SettingsStore(context: Context) : SettingsSource {
    private val prefs = context.getSharedPreferences("lifeline_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()
    override val value: AppSettings get() = _state.value

    private fun load(): AppSettings {
        val defaultName = "User-" + (Build.MODEL ?: "Phone").replace(" ", "").take(8)
        return AppSettings(
            displayName = prefs.getString("name", defaultName) ?: defaultName,
            defaultTtl = prefs.getInt("ttl", 8),
            responderKey = prefs.getString("responderKey", "") ?: "",
            gatewayUrl = prefs.getString("gatewayUrl", "") ?: "",
            gatewayKey = prefs.getString("gatewayKey", "") ?: "",
            roundLocationWhenOpen = prefs.getBoolean("round", false),
            meshEnabled = prefs.getBoolean("mesh", true),
            allowedPeers = prefs.getString("allowedPeers", "") ?: ""
        )
    }

    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(_state.value)
        prefs.edit()
            .putString("name", s.displayName)
            .putInt("ttl", s.defaultTtl)
            .putString("responderKey", s.responderKey)
            .putString("gatewayUrl", s.gatewayUrl)
            .putString("gatewayKey", s.gatewayKey)
            .putBoolean("round", s.roundLocationWhenOpen)
            .putBoolean("mesh", s.meshEnabled)
            .putString("allowedPeers", s.allowedPeers)
            .apply()
        _state.value = s
    }
}
