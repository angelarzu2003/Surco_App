package dev.angel.sonora.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.playback.PlaybackController
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Lo que muestra la tarjeta "Sigue donde te quedaste"; [playing]: ya suena (o está por sonar). */
data class ResumeSong(val title: String, val artist: String, val artworkUri: String?, val playing: Boolean)

/** La canción que se quedó en pausa, para la tarjeta "Sigue donde te quedaste" de Inicio. */
@HiltViewModel
class ResumeViewModel @Inject constructor(private val playback: PlaybackController) : ViewModel(screenScope()) {

    /** Al día aunque Inicio no se vea: al volver se decide con ella si sale la tarjeta. */
    val song: StateFlow<ResumeSong?> = playback.state.map(::songOf)
        .stateIn(viewModelScope, SharingStarted.Eagerly, songOf(playback.state.value))

    val progress: Flow<PlaybackProgress> = playback.progress

    fun resume() = playback.togglePlayPause()

    private companion object {
        fun songOf(state: PlaybackState): ResumeSong? =
            state.current?.let { ResumeSong(it.title, it.artist, it.artworkUri, state.showsPause) }
    }
}
