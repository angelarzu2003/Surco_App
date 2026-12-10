package dev.angel.sonora.core.domain.model

@JvmInline
value class TrackId(val value: Long)

/** De dónde viene una canción: el teléfono o un catálogo en línea. */
enum class TrackSource(val key: String) {
    LOCAL("local"),
    AUDIUS("audius"),
    JAMENDO("jamendo"),
    YOUTUBE("youtube"),
    ARCHIVE("archive"),

    /** Catálogo FLAC propio, servido desde el backend que controla el dueño. */
    OWNED_FLAC("owned_flac"),

    /** Música de videojuegos: la página del dueño (engine/streaming/.../KhinsiderProvider.kt). */
    KHINSIDER("khinsider"),
    ;

    val isRemote: Boolean get() = this != LOCAL

    companion object {
        fun fromKey(key: String): TrackSource = entries.firstOrNull { it.key == key } ?: LOCAL
    }
}

data class Track(
    val id: TrackId,
    val source: TrackSource,
    val uri: String,
    val title: String,
    /** Vacío cuando el archivo no trae artista; la UI muestra "Artista desconocido". */
    val artist: String,
    val album: String,
    val albumId: Long?,
    val durationMs: Long,
    val trackNumber: Int?,
    val year: Int?,
    val genre: String?,
    /** Carpeta relativa, por ejemplo "Music/Rock/". */
    val folder: String?,
    val mimeType: String?,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val sizeBytes: Long?,
    val artworkUri: String?,
    val dateAddedEpochSec: Long,
    val liked: Boolean,
    /** Solo para canciones en línea: ya está en el teléfono y suena sin red. */
    val downloaded: Boolean = false,
) {
    val codec: AudioCodec get() = AudioCodec.fromMimeType(mimeType)

    val quality: QualityLevel
        get() = QualityClassifier.classify(codec, bitDepth, sampleRateHz, bitrateKbps)

    val isRemote: Boolean get() = source.isRemote

    /** Archivos locales y descargas suenan sin conexión; lo demás necesita red. */
    val playableOffline: Boolean get() = !isRemote || downloaded
}
