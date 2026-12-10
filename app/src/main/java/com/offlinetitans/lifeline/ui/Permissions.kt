package com.offlinetitans.lifeline.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Runtime permission rules for the mesh. Location is NEVER required to create or send a message. */
object Permissions {
    /** Everything we ask for in one dialog. */
    fun all(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= 31) {
            add(Manifest.permission.BLUETOOTH_ADVERTISE)
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
        add(Manifest.permission.ACCESS_FINE_LOCATION)
        add(Manifest.permission.ACCESS_COARSE_LOCATION)
    }.toTypedArray()

    private fun granted(ctx: Context, p: String) =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    /** Permissions without which Nearby Connections cannot work at all. */
    fun missingForMesh(ctx: Context): List<String> = buildList {
        if (Build.VERSION.SDK_INT >= 31) {
            listOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
                .filterNot { granted(ctx, it) }.forEach { add(it) }
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, Manifest.permission.NEARBY_WIFI_DEVICES)) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        // Android 11 (30) and 12 (31) still tie Bluetooth discovery to location.
        if (Build.VERSION.SDK_INT <= 31 && !granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    fun meshReady(ctx: Context) = missingForMesh(ctx).isEmpty()
    fun hasLocation(ctx: Context) =
        granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION) || granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)
}
