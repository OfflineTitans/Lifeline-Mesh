package com.offlinetitans.lifeline.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinetitans.lifeline.models.MessageType
import com.offlinetitans.lifeline.ui.MainViewModel
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

private fun configureOsmdroid(ctx: Context) {
    val cfg = Configuration.getInstance()
    cfg.userAgentValue = ctx.packageName
    val base = File(ctx.filesDir, "osmdroid")
    cfg.osmdroidBasePath = base
    cfg.osmdroidTileCache = File(base, "tiles")
    cfg.expirationOverrideDuration = 30L * 24 * 3600 * 1000   // keep viewed tiles for 30 days
}

/**
 * OpenStreetMap via osmdroid. Tiles you looked at while online are cached on the phone and shown offline.
 * Message markers are drawn by the app itself, so they appear even when there are no tiles at all.
 * (Bulk-downloading OSM tiles is against the OSM tile policy, so there is no "download region" button.)
 */
@Composable
fun MapScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val messages by vm.messages.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val located = messages.filter { it.latitude != null && it.longitude != null }.take(200)

    val mapView = remember {
        configureOsmdroid(ctx)
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(5.0)
            controller.setCenter(GeoPoint(22.0, 79.0))
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) mapView.onResume()
            if (event == Lifecycle.Event.ON_PAUSE) mapView.onPause()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(obs)
            mapView.onDetach()
        }
    }

    Column(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.weight(1f),
            update = { view ->
                view.setUseDataConnection(online)
                view.overlays.clear()
                located.forEach { m ->
                    val marker = Marker(view)
                    marker.position = GeoPoint(m.latitude!!, m.longitude!!)
                    marker.title = MessageType.from(m.type).label
                    marker.snippet = (m.text ?: "") + "  ·  " + m.senderName
                    marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    view.overlays.add(marker)
                }
                if (located.isNotEmpty()) {
                    view.controller.setZoom(14.0)
                    view.controller.setCenter(GeoPoint(located.first().latitude!!, located.first().longitude!!))
                }
                view.invalidate()
            }
        )
        Text(
            "${located.size} message(s) with location · " +
                (if (online) "online: tiles load and are cached" else "offline: only previously cached tiles are shown") +
                " · © OpenStreetMap contributors",
            fontSize = 12.sp, modifier = Modifier.padding(8.dp)
        )
    }
}
