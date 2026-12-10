package com.offlinetitans.lifeline.ui

import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import androidx.core.location.LocationManagerCompat

/** Bluetooth / location switches that silently break discovery when they are off. */
data class SystemStatus(val bluetoothOn: Boolean, val locationOn: Boolean) {
    companion object {
        fun read(ctx: Context): SystemStatus {
            val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            return SystemStatus(
                bluetoothOn = bm?.adapter?.isEnabled ?: false,
                locationOn = lm?.let { LocationManagerCompat.isLocationEnabled(it) } ?: false
            )
        }
    }
}
