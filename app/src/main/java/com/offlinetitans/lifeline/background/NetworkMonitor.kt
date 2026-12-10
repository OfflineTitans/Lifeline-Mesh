package com.offlinetitans.lifeline.background

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tells the UI whether any network (Wi-Fi / cellular) exists and fires [onOnline] when one appears. */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online.asStateFlow()
    @Volatile var onOnline: (() -> Unit)? = null

    init {
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    val ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    val was = _online.value
                    _online.value = ok
                    if (ok && !was) onOnline?.invoke()
                }

                override fun onLost(network: Network) {
                    _online.value = false
                }
            })
        } catch (e: Exception) {
            _online.value = false
        }
    }
}
