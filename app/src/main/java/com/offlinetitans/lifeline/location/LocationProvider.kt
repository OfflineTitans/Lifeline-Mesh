package com.offlinetitans.lifeline.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.offlinetitans.lifeline.mesh.GeoFix
import com.offlinetitans.lifeline.mesh.LocationSource
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Best-effort GPS. Never required: returns null when permission/GPS is unavailable. */
class LocationProvider(private val context: Context) : LocationSource {
    private val client = LocationServices.getFusedLocationProviderClient(context)

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override suspend fun current(): GeoFix? = currentLocation()?.let { GeoFix(it.latitude, it.longitude) }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        if (!hasPermission()) return null
        return try {
            val fresh = withTimeoutOrNull(6_000) {
                val cts = CancellationTokenSource()
                try {
                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
                } finally {
                    cts.cancel()
                }
            }
            fresh ?: withTimeoutOrNull(2_000) { client.lastLocation.await() }
        } catch (e: Exception) {
            null
        }
    }
}
