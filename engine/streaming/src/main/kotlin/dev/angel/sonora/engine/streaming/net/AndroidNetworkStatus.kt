package dev.angel.sonora.engine.streaming.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.di.StreamingScope
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Conexión con internet (ConnectivityManager, y [InternetProbe] si Android no la da por buena) y el ajuste "Solo
 * descargadas".
 */
@Singleton
class AndroidNetworkStatus @Inject constructor(
    @ApplicationContext context: Context,
    settings: CurrentSettings,
    probe: InternetProbe,
    @StreamingScope scope: CoroutineScope,
) : NetworkStatus {

    private val manager = context.getSystemService(ConnectivityManager::class.java)

    private val online = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.link(network))
            }

            override fun onLost(network: Network) {
                trySend(Link(LinkState.NONE))
            }
        }
        trySend(linkNow())
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.reachable(probe::reachable)

    // Algunos Android 11 no dejan registrar el aviso de red (SecurityException) y sin reintentar la app se quedaba con lo
    // que había al abrirla: "sin conexión" hasta cerrarla.
    override val canStream: StateFlow<Boolean> = combine(online, settings.flow) { connected, streaming ->
        connected &&
            !streaming.offlineMode
    }
        .keepTrying()
        .stateIn(scope, SharingStarted.Eagerly, initialValue = linkNow().state == LinkState.CONFIRMED)

    override val downloadedOnly: StateFlow<Boolean> = settings.flow.map { it.offlineMode }
        .keepTrying()
        .stateIn(scope, SharingStarted.Eagerly, initialValue = false)

    private val metered = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            }
        }
        trySend(manager.isActiveNetworkMetered)
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.keepTrying().distinctUntilChanged()

    override val isMetered: StateFlow<Boolean> = metered.stateIn(scope, SharingStarted.Eagerly, manager.isActiveNetworkMetered)

    override val networkChanges: Flow<Long> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(network.networkHandle)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.keepTrying().distinctUntilChanged()

    private fun linkNow(): Link {
        val network = manager.activeNetwork ?: return Link(LinkState.NONE)
        return manager.getNetworkCapabilities(network)?.link(network) ?: Link(LinkState.NONE)
    }

    private fun NetworkCapabilities.link(network: Network): Link = when {
        !hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> Link(LinkState.NONE)
        hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> Link(LinkState.CONFIRMED, network.networkHandle)
        else -> Link(LinkState.UNCONFIRMED, network.networkHandle)
    }
}
