package dev.angel.sonora.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.LibraryRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Modo coche: controles grandes y tres atajos que no piden buscar nada mientras se maneja. */
@HiltViewModel
class CarModeViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val recommender: Recommender,
    private val library: LibraryRepository,
) : ViewModel(screenScope()) {

    val state: StateFlow<PlaybackState> = controller.state

    fun togglePlayPause() = controller.togglePlayPause()

    fun next() = controller.skipNext()

    fun previous() = controller.skipPrevious()

    /** "Para ti" de Inicio; si todavía no hay, lo más escuchado de tu biblioteca al azar. */
    fun playForYou() {
        viewModelScope.launch {
            val home = withTimeoutOrNull(HOME_TIMEOUT_MS) { recommender.observeHome().first() }
            val mix = home?.forYou ?: home?.discoveries
            if (mix != null && mix.tracks.isNotEmpty()) {
                controller.play(mix.tracks, origin = PlayOrigin.RECOMMENDATION)
            } else {
                shuffleLibrary()
            }
        }
    }

    /** Radio infinita desde lo que suena (sin canción, desde la biblioteca). */
    fun startRadio() {
        val current = state.value.current ?: return shuffleLibrary()
        viewModelScope.launch {
            val seed = library.getTracks(listOf(current.trackId)).firstOrNull() ?: return@launch
            val radio = try {
                recommender.radio(seed)
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Sin análisis ni red la radio puede fallar: se sigue con lo que suena.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAY_RADIO, e)
                return@launch
            }
            if (radio.tracks.isNotEmpty()) {
                controller.play(
                    listOf(seed) + radio.tracks.filterNot {
                        it.id == seed.id
                    },
                    origin = PlayOrigin.RECOMMENDATION,
                )
            }
        }
    }

    fun shuffleLibrary() {
        viewModelScope.launch {
            val all = library.observeTracks(TrackFilter.All).first()
            if (all.isNotEmpty()) controller.play(all, shuffle = true)
        }
    }

    private companion object {
        const val HOME_TIMEOUT_MS = 3_000L
    }
}
