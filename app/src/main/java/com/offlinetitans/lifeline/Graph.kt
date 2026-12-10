package com.offlinetitans.lifeline

import android.app.Application
import com.offlinetitans.lifeline.background.NetworkMonitor
import com.offlinetitans.lifeline.backend.GatewaySync
import com.offlinetitans.lifeline.communication.NearbyTransport
import com.offlinetitans.lifeline.communication.PeerFilter
import com.offlinetitans.lifeline.data.SettingsStore
import com.offlinetitans.lifeline.database.AppDatabase
import com.offlinetitans.lifeline.location.LocationProvider
import com.offlinetitans.lifeline.mesh.MeshEngine
import com.offlinetitans.lifeline.repository.MessageRepository
import com.offlinetitans.lifeline.security.CryptoManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Tiny service locator (no DI framework, easy to read). Created once in [LifelineApp]. */
object Graph {
    lateinit var settings: SettingsStore
    lateinit var db: AppDatabase
    lateinit var repo: MessageRepository
    lateinit var crypto: CryptoManager
    lateinit var location: LocationProvider
    lateinit var transport: NearbyTransport
    lateinit var engine: MeshEngine
    lateinit var gateway: GatewaySync
    lateinit var network: NetworkMonitor
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun init(app: Application) {
        settings = SettingsStore(app)
        db = AppDatabase.build(app)
        repo = MessageRepository(db)
        crypto = CryptoManager(app)
        location = LocationProvider(app)
        transport = NearbyTransport(app) { PeerFilter.parse(settings.value.allowedPeers) }
        engine = MeshEngine(repo, crypto, settings, location, transport)
        gateway = GatewaySync(repo, settings, engine)
        network = NetworkMonitor(app)
        // Whenever a network appears, or a new message is stored while online, try to flush to the backend.
        network.onOnline = { scope.launch { gateway.syncOnce() } }
        // Test-topology filter: apply immediately to connections that already exist.
        scope.launch { settings.state.map { it.allowedPeers }.distinctUntilChanged().collect { transport.enforceFilter() } }
        engine.onMessageStored = { if (network.online.value) scope.launch { gateway.syncOnce() } }
    }
}
