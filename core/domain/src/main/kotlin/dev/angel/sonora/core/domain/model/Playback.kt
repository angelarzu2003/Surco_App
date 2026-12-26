package dev.angel.sonora.core.domain.model

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
    ;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

/** Un elemento de la cola. [key] es único aunque la misma canción esté dos veces. */
data class QueueItem(
    val key: String,
    val trackId: TrackId,
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val durationMs: Long,
    /** La puso el recomendador (un mix): la cola se alarga sola con más canciones parecidas. */
    val recommended: Boolean = false,
    /** false si es un archivo que ya estaba en el teléfono: su artista viene de las etiquetas y no se abre su página. */
    val artistLinkable: Boolean = true,
)

data class PlaybackState(
    val queue: List<QueueItem> = emptyList(),
    /** De dónde viene la cola: un álbum, una lista o un mix (null: sin nombre). */
    val queueTitle: String? = null,
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val format: StreamFormat? = null,
    val error: AppError? = null,
    /** 0.5×–2×; cambia el ritmo sin cambiar el tono. */
    val speed: Float = 1f,
    val sleepTimer: SleepTimer? = null,
    /** Ya se pidió reproducir y todavía carga: el botón muestra la pausa (se puede cancelar) y un aro. */
    val isLoading: Boolean = false,
) {
    /** El botón principal pausa: suena o está por sonar. */
    val showsPause: Boolean get() = isPlaying || isLoading
    val current: QueueItem? get() = queue.getOrNull(currentIndex)
    val hasNext: Boolean get() = repeatMode != RepeatMode.OFF || currentIndex < queue.lastIndex
}

/** Temporizador de apagado: a una hora fija o al terminar la canción actual. */
sealed interface SleepTimer {
    data class At(val endsAtMs: Long) : SleepTimer
    data object EndOfTrack : SleepTimer

    companion object {
        val MINUTES = listOf(5, 15, 30, 45, 60, 90)
        val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}

data class PlaybackProgress(val positionMs: Long = 0, val bufferedMs: Long = 0, val durationMs: Long = 0) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Señal explícita del usuario sobre una canción. */
enum class Feedback { LIKE, DISLIKE }

enum class PlayEndReason { COMPLETED, SKIPPED, STOPPED }

enum class PlayOrigin { MANUAL, RECOMMENDATION }

enum class AudioOutput { BLUETOOTH, WIRED, USB, SPEAKER, UNKNOWN }

/** Por dónde sale el audio ahora mismo. */
data class AudioRoute(
    val output: AudioOutput = AudioOutput.UNKNOWN,
    val deviceName: String? = null,
    /**
     * Codecs Bluetooth que soporta el teléfono (Android 15+). El codec activo lo negocia Android con los audífonos
     * y no se expone a las apps: se activa en Opciones de desarrollador → Códec de audio Bluetooth.
     */
    val supportedCodecs: List<String> = emptyList(),
    /** La lista de codecs necesita el permiso de Bluetooth (se puede pedir). */
    val codecsNeedPermission: Boolean = false,
    val bitPerfect: Boolean = false,
    /** Los audífonos Bluetooth conectados, con lo que se sabe de su códec (null si la salida no es Bluetooth). */
    val headphones: Headphones? = null,
    /** Van por LE Audio (el Bluetooth nuevo): su códec es LC3 y ahí no existe LDAC. */
    val leAudio: Boolean = false,
    val link: HeadphonesLink = HeadphonesLink.NONE,
    /** A qué frecuencia mezcla Android el sonido para esta salida; null si no se sabe. */
    val mixerRateHz: Int? = null,
)

/**
 * Vincular los audífonos con Surco: Android lo pregunta una vez y a cambio la app puede leer su códec cuando quiera y
 * pedirles el mejor.
 */
enum class HeadphonesLink {
    /** No hay audífonos Bluetooth, falta el permiso o este Android no lo ofrece. */
    NONE,
    AVAILABLE,
    LINKED,
}

/** Señal implícita para el recomendador (tabla PlayEvent del plan). */
data class PlayEvent(
    val trackId: TrackId,
    val startedAtMs: Long,
    val listenedMs: Long,
    val durationMs: Long,
    val endReason: PlayEndReason,
    val origin: PlayOrigin,
    val output: AudioOutput,
) {
    val fraction: Float
        get() = if (durationMs > 0) (listenedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * Una escucha que viene de otra app (el historial de YouTube Music de Google Takeout): solo se sabe la canción y
 * cuándo sonó, no cuánto se escuchó. [durationMs] 0 = no se sabe.
 */
data class ImportedPlay(val trackId: TrackId, val startedAtMs: Long, val durationMs: Long = 0)
