package dev.angel.sonora.core.domain.model

/**
 * Quién entrega el audio. Una fuente puede tener varios proveedores: YouTube tiene la cadena A (NewPipe),
 * B (yt-dlp en tu PC) y C (Piped). [FALLBACK] es el Plan D: la misma canción en otra fuente.
 */
enum class ProviderId(val key: String, val source: TrackSource?, val plan: String) {
    AUDIUS("audius", TrackSource.AUDIUS, ""),
    JAMENDO("jamendo", TrackSource.JAMENDO, ""),
    ARCHIVE("archive", TrackSource.ARCHIVE, ""),
    OWNED_FLAC("owned_flac", TrackSource.OWNED_FLAC, ""),
    KHINSIDER("khinsider", TrackSource.KHINSIDER, ""),
    NEWPIPE("newpipe", TrackSource.YOUTUBE, "A"),
    YTDLP("ytdlp", TrackSource.YOUTUBE, "B"),
    INNERTUBE("innertube", TrackSource.YOUTUBE, "C"),
    FALLBACK("fallback", null, "D"),
    ;

    companion object {
        fun fromKey(key: String): ProviderId? = entries.firstOrNull { it.key == key }
    }
}

/** Canción de un catálogo en línea tal como llega del proveedor, antes de guardarla en la base. */
data class RemoteTrack(
    val source: TrackSource,
    val sourceId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long,
    val artworkUrl: String? = null,
    val genre: String? = null,
    /** El artista o la licencia permiten descargar el archivo original. */
    val downloadable: Boolean = false,
    val licenseUrl: String? = null,
    /** Reproducciones según la plataforma, si las dice (no se guardan: solo sirven para ordenar al buscar). */
    val views: Long? = null,
    /** Grabación de un concierto: no es la de estudio aunque el título coincida. */
    val live: Boolean = false,
    /**
     * La plataforma verificó la cuenta que lo subió (Audius, la radio de YouTube Music). null = la fuente no lo dice.
     * false = una cuenta sin verificar o un disco subido sin licencia (Internet Archive): suele ser alguien resubiendo
     * canciones ajenas, y no se usa si está la versión oficial.
     */
    val official: Boolean? = null,
    /** Lo que pesa su archivo, si la fuente lo dice al buscar (no se guarda: solo sirve para reconocer el Hi-Res). */
    val sizeBytes: Long? = null,
) {
    /** URI estable con la que se guarda; la URL real del audio se resuelve al reproducir porque caduca. */
    val uri: String get() = remoteUri(source, sourceId)

    companion object {
        const val SCHEME = "sonora"

        fun remoteUri(source: TrackSource, sourceId: String): String = "$SCHEME://${source.key}/$sourceId"

        /** Devuelve (fuente, id) de un URI `sonora://fuente/id`, o null si no es uno. */
        fun parseUri(uri: String): Pair<TrackSource, String>? {
            val prefix = "$SCHEME://"
            if (!uri.startsWith(prefix)) return null
            val rest = uri.removePrefix(prefix)
            val source = TrackSource.entries.firstOrNull { it.isRemote && rest.startsWith("${it.key}/") } ?: return null
            val id = rest.removePrefix("${source.key}/")
            return if (id.isEmpty()) null else source to id
        }
    }
}

/** Una forma concreta de obtener el audio de una canción: URL, formato y calidad. */
data class StreamCandidate(
    val provider: ProviderId,
    val url: String,
    val mimeType: String?,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val sizeBytes: Long? = null,
    /** Momento (epoch ms) en que la URL deja de servir; null si no caduca. */
    val expiresAtMs: Long? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    val codec: AudioCodec get() = AudioCodec.fromMimeType(mimeType)
    val quality: QualityLevel get() = QualityClassifier.classify(codec, bitDepth, sampleRateHz, bitrateKbps)
}

/** Resultado de resolver una canción: el audio elegido y si viene del teléfono (descarga) o de la red. */
data class ResolvedStream(val candidate: StreamCandidate, val isOffline: Boolean = false)

/**
 * Resultados en línea agrupados por fuente; [failed] lista las fuentes que no respondieron y [offline] indica
 * que no se buscó porque no hay red (o está activo "Solo descargadas").
 */
data class OnlineSearchResults(
    val query: String,
    val bySource: Map<TrackSource, List<RemoteTrack>>,
    val failed: Set<TrackSource> = emptySet(),
    val offline: Boolean = false,
) {
    val isEmpty: Boolean get() = bySource.values.all { it.isEmpty() }

    companion object {
        fun empty(query: String = "") = OnlineSearchResults(query, emptyMap())
    }
}

/** Género o estado de ánimo de Explorar; cada catálogo lo traduce a su propio filtro. */
enum class ExploreGenre(val audiusGenre: String?, val jamendoTag: String) {
    ELECTRONIC("Electronic", "electronic"),
    HIP_HOP("Hip-Hop/Rap", "hiphop"),
    LOFI("Lo-Fi", "lofi"),
    POP("Pop", "pop"),
    ROCK("Rock", "rock"),
    JAZZ("Jazz", "jazz"),
    CLASSICAL("Classical", "classical"),
    AMBIENT("Ambient", "ambient"),
    LATIN("Latin", "latin"),
    RNB("R&B/Soul", "rnb"),
    CHILL(null, "chillout"),
    WORKOUT(null, "energetic"),
}

enum class DownloadState { QUEUED, RUNNING, DONE, FAILED }

/** Archivo descargado en el almacenamiento privado de la app. */
data class DownloadedFile(
    val path: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
)

data class Download(
    val track: Track,
    val state: DownloadState,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val provider: ProviderId?,
    val createdAtMs: Long,
    /** Motivo del último fallo ("HTTP 403", "Tiempo agotado"…), sin URLs. */
    val error: String? = null,
    /** El archivo, con su formato; null si todavía no está completo. */
    val file: DownloadedFile? = null,
) {
    val progress: Float?
        get() = totalBytes?.takeIf { it > 0 }?.let { (downloadedBytes.toFloat() / it).coerceIn(0f, 1f) }
}

/** Estado del interruptor de un proveedor (circuit breaker). */
enum class CircuitState { CLOSED, OPEN, HALF_OPEN }

/** Lo que muestra la pantalla Diagnóstico por proveedor. */
data class ProviderStatus(
    val provider: ProviderId,
    val enabled: Boolean,
    val circuit: CircuitState,
    val successes24h: Int,
    val failures24h: Int,
    val latencyP95Ms: Long?,
    val score: Double,
    val lastError: String?,
    val lastFailureAtMs: Long?,
)

/** Un intento de resolver con un proveedor; alimenta el puntaje y el Diagnóstico. */
data class ProviderEvent(val provider: ProviderId, val atMs: Long, val success: Boolean, val latencyMs: Long, val error: String? = null)
