package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** "Tus audífonos": los que están conectados y los que ya se conectaron, con el códec que usan y lo máximo que pueden. */
@HiltViewModel
class HeadphonesViewModel @Inject constructor(private val monitor: AudioRouteMonitor) : ViewModel(screenScope()) {
    val route: StateFlow<AudioRoute> = monitor.route
    val known: StateFlow<List<Headphones>> = monitor.knownHeadphones

    /** Al entrar, al volver a la pantalla y tras conceder el permiso. */
    fun refresh() = monitor.refresh()
}
