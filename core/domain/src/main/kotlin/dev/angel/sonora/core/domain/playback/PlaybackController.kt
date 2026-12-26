package dev.angel.sonora.core.domain.playback

import android.content.IntentSender
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaybackProgress
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/** Una canción que no abrió y se pasó a la siguiente. [fileMissing]: su archivo ya no está (o la tarjeta SD no está puesta). */
data class SkippedSong(val title: String, val fileMissing: Boolean)

/** Lo que la UI puede pedirle al reproductor. La implementación vive en :engine:playback. */
interface PlaybackController {
    val state: StateFlow<PlaybackState>

    /** Emite la posición periódicamente mientras alguien la observa. */
    val progress: Flow<PlaybackProgress>

    /** Las que no abrieron: sin decirlo, tocar una canción y que suene otra parece una falla. */
    val skipped: Flow<SkippedSong> get() = emptyFlow()

    /**
     * [origin]: si la lista la armó el recomendador (el bandido aprende de lo que se salta). [from]: de dónde viene la
     * cola ("Reproduciendo de Nectar"); null si no tiene un nombre.
     */
    fun play(
        tracks: List<Track>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        origin: PlayOrigin = PlayOrigin.MANUAL,
        from: String? = null,
    )
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)

    /** Agrega al final canciones del recomendador (mix infinito): cuentan como recomendadas para el bandido. */
    fun appendRecommended(tracks: List<Track>)

    fun togglePlayPause()
    fun skipNext()
    fun skipPrevious()
    fun seekTo(positionMs: Long)
    fun toggleShuffle()
    fun cycleRepeatMode()

    fun playQueueItem(index: Int)
    fun moveQueueItem(from: Int, to: Int)
    fun removeQueueItem(index: Int)

    fun setSpeed(speed: Float)

    /** null lo cancela. Lo maneja el servicio: sigue corriendo aunque se cierre la app. */
    fun setSleepTimer(timer: SleepTimer?)
}

/** Salida de audio actual (altavoz, cable, USB, Bluetooth con su codec). La implementación vive en :engine:playback. */
interface AudioRouteMonitor {
    val route: StateFlow<AudioRoute>

    /** Los audífonos Bluetooth que Surco vio, los conectados primero y luego los más recientes. */
    val knownHeadphones: StateFlow<List<Headphones>>

    /** Vuelve a leer la ruta (p. ej. tras conceder el permiso de Bluetooth). */
    fun refresh()

    /**
     * Prepara la pregunta de Android para vincular los audífonos conectados; la pantalla la muestra. null si Android no
     * la ofrece o los audífonos ya no están.
     */
    suspend fun linkHeadphones(): IntentSender?

    /** Android olvida el vínculo: Surco deja de leer y de pedir su códec. */
    fun unlinkHeadphones()

    /** Vuelve a pedir el mejor códec (al conectarlos ya se pide solo, una vez). */
    fun askBestCodec()
}

/** Espectro de lo que suena, para el visualizador: bandas de 0 a 1, de graves a agudos. */
interface AudioSpectrum {
    /** Android exige el permiso de grabar audio para leer el sonido de la sesión (la app no graba nada). */
    val permissionGranted: Boolean

    /** [count] bandas unas 20 veces por segundo; no emite nada sin permiso o si el teléfono no lo permite. */
    fun bands(count: Int): Flow<FloatArray>
}
