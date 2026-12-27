package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.AcousticFingerprint
import dev.angel.sonora.core.domain.model.DownloadStorage
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TagSuggestion
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import kotlin.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf

/**
 * Una fuente de música en línea. Agregar una nueva es crear una clase que implemente esta interfaz y
 * registrarla con Hilt (`@IntoSet`); ni el reproductor ni la cadena cambian.
 */
interface SourceProvider {
    val id: ProviderId

    /** false si el usuario lo apagó o falta su configuración (clave, URL del servicio). */
    fun isEnabled(settings: StreamingSettings): Boolean

    /** false si solo consigue el audio: no se le pregunta al buscar (su lista vacía parecería "no hay resultados"). */
    val canSearch: Boolean get() = true

    /** Cuánto se espera su búsqueda; null = lo normal. Para fuentes lentas que abren discos enteros al buscar. */
    val searchTimeout: Duration? get() = null

    /** Solo los proveedores que también son catálogo devuelven resultados. */
    suspend fun search(query: String, limit: Int): List<RemoteTrack> = emptyList()

    /** Las canciones de los discos de [artist], donde [search] no mira los nombres de las canciones; vacío si con ella basta. */
    suspend fun songsBy(artist: String): List<RemoteTrack> = emptyList()

    suspend fun trending(genre: ExploreGenre?, limit: Int): List<RemoteTrack> = emptyList()

    /** Lo que el catálogo sugiere mientras se escribe (YouTube Music); vacío si no ofrece sugerencias. */
    suspend fun suggestions(query: String): List<String> = emptyList()

    /** Formas de obtener el audio de [track], de mejor a peor calidad. Lanza excepción si falla. */
    suspend fun resolve(track: RemoteTrack): List<StreamCandidate>

    /**
     * Adelanta lo que la primera canción de la sesión tendría que preparar (NewPipe: bajar el reproductor de YouTube).
     * Opcional: por defecto no hace nada. Si falla, la cadena lo ignora y la canción se resuelve como siempre.
     */
    suspend fun prepare() = Unit
}

/**
 * La marca del error de [StreamResolver.resolve] cuando ya se probaron todas las fuentes: repetir la petición enseguida solo
 * alarga el silencio (el reproductor llegó a pasar un minuto "cargando", 22/12/2026).
 */
interface NoSourceLeft

/** Busca y explora en los catálogos en línea activos, y guarda en la base las pistas que el usuario toca. */
interface OnlineCatalog {
    /** Fuentes que se pueden consultar con los ajustes actuales. */
    val availableSources: Flow<Set<TrackSource>>

    suspend fun search(query: String): OnlineSearchResults

    /**
     * Igual que [search], pero emite resultados parciales en cuanto responde cada fuente (la más rápida aparece
     * primero) y termina con el resultado completo. La última emisión es la definitiva.
     */
    fun searchProgressive(query: String): Flow<OnlineSearchResults> = flow { emit(search(query)) }

    /**
     * Solo en [source] (para identificar una canción basta YouTube: no se pregunta a los demás catálogos). Null si no
     * respondió; vacía si no tiene nada.
     */
    suspend fun searchIn(source: TrackSource, query: String): List<RemoteTrack>? = search(query).bySource[source]

    /**
     * Lo de [source] como sale en [search], sin preguntar a las demás: en la prueba del 23/12/2026 YouTube contestaba en
     * 1 s y la última fuente en 15, y la página de un artista se quedaba en blanco todo ese rato. Vacía si falla.
     */
    suspend fun searchOnly(source: TrackSource, query: String): List<RemoteTrack> = searchIn(source, query).orEmpty()

    /** Sugerencias para completar [query] del primer catálogo activo que las ofrezca; vacío sin red. */
    suspend fun suggestions(query: String): List<String> = emptyList()

    suspend fun trending(source: TrackSource, genre: ExploreGenre? = null): List<RemoteTrack>

    /** Guarda las pistas (o reutiliza las que ya estaban) y las devuelve con su id, en el mismo orden. */
    suspend fun save(tracks: List<RemoteTrack>): List<Track>
}

/** Artistas parecidos según escuchas reales de otras personas (ListenBrainz); solo recibe un nombre de artista. */
interface SimilarArtistsSource {
    /** Nombres de artistas similares, del más al menos parecido; vacío si no se encontró o no hay red. */
    suspend fun similarTo(artist: String, limit: Int): List<String>
}

/** Lo que una plataforma sugiere después de una canción ("a continuación"); solo recibe esa canción. */
interface RelatedTracksSource {
    /** Vacío si esta fuente no la conoce; lanza excepción si falla. */
    suspend fun relatedTo(track: Track, limit: Int): List<RemoteTrack>
}

/** Lo más escuchado de una búsqueda (un artista, un género) con sus reproducciones, como "Lo más popular" de YouTube Music. */
interface PopularTracksSource {
    /** De más a menos reproducciones ([RemoteTrack.views]); vacío si esta fuente está apagada. Lanza excepción si falla. */
    suspend fun popular(query: String, limit: Int): List<RemoteTrack>
}

/**
 * Cabeceras con las que YouTube acepta descargar una URL de audio o video: el agente del cliente que la firmó
 * (Android, iPhone, visionOS) o el de navegador con Origin/Referer. Con otras responde 403.
 */
interface YouTubeStreamHeaders {
    /** Vacío si no es una URL de YouTube. */
    fun forUrl(url: String): Map<String, String>
}

/** Convierte una pista en línea en audio reproducible siguiendo la cadena 0 → proveedores → D. */
interface StreamResolver {
    suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream

    /**
     * Como [resolve], pero para otro aparato (DLNA) que solo entiende algunos formatos: entre lo que ofrece el plan se
     * elige uno que [accept] admita. Si ninguno sirve, lo mismo que [resolve].
     */
    suspend fun resolveFor(source: TrackSource, sourceId: String, accept: (StreamCandidate) -> Boolean): ResolvedStream =
        resolve(source, sourceId)

    /** La URL dejó de servir a mitad de canción: se descarta y el proveedor suma un fallo. */
    fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?)

    /** Resuelve por adelantado (canción actual y siguientes de la cola). */
    suspend fun prefetch(items: List<Pair<TrackSource, String>>)

    /**
     * Prepara los planes activos en segundo plano (ver [SourceProvider.prepare]) para que la primera canción de la
     * sesión pague menos arranque en frío. Opcional: por defecto no hace nada. No lanza excepciones.
     */
    suspend fun prepare() = Unit

    /** Lo último que se entregó para esa canción (formato real y plan), para el indicador de calidad. */
    fun lastServed(source: TrackSource, sourceId: String): ResolvedStream?
}

/** Una versión de una canción con su calidad, para "Buscar mejor versión" (plan, "Buscar canción y opciones de calidad"). */
data class QualityOption(
    /** La versión en línea; null si es el archivo que ya tienes en el teléfono. */
    val remote: RemoteTrack?,
    val title: String,
    val artist: String,
    val candidate: StreamCandidate,
    val sizeBytes: Long?,
    /** El peso se calculó con bitrate × duración porque la fuente no lo dio. */
    val sizeEstimated: Boolean,
) {
    val isLocal: Boolean get() = remote == null
}

/** Busca la misma canción en la biblioteca y en todas las fuentes activas, de mayor a menor calidad. */
interface QualityOptionsFinder {
    suspend fun find(title: String, artist: String, durationMs: Long): List<QualityOption>

    /**
     * Lo mismo, entregado por partes: cada lista trae todo lo encontrado hasta ese momento, ya ordenado. Con la [uri] de una
     * canción de internet, sus propios formatos salen sin buscarla.
     */
    fun findProgressive(title: String, artist: String, durationMs: Long, uri: String = ""): Flow<List<QualityOption>> =
        flow { emit(find(title, artist, durationMs)) }

    /** Busca la versión FLAC sin retrasar la carga inicial de las demás calidades. */
    suspend fun findFlac(title: String, artist: String, durationMs: Long): List<QualityOption>

    /** Lo mismo que [findFlac], pero cada archivo se entrega en cuanto está listo: abrir cada uno tarda unos 9 s. */
    fun findFlacProgressive(title: String, artist: String, durationMs: Long): Flow<List<QualityOption>> =
        flow { emit(findFlac(title, artist, durationMs)) }

    /** Para "Mejorar calidad": las versiones de [track] mejores que [than]. */
    suspend fun findBetter(track: Track, than: QualityLevel): BetterVersions = BetterVersions()
}

/** Lo que se encontró para "Mejorar calidad". */
data class BetterVersions(
    /** Una por calidad, de mejor a peor. */
    val options: List<QualityOption> = emptyList(),
    /** false si alguna fuente falló y podría haber algo mejor que esto: hay que volver a preguntar. */
    val complete: Boolean = true,
)

/** Espacio de las descargas: lo que ocupan, el límite elegido y lo que queda libre en el teléfono. */
interface DownloadSpace {
    suspend fun storage(): DownloadStorage

    fun observe(): Flow<DownloadStorage>
}

/** Qué hace ahora la cola de descargas: si algo baja en este momento y, si no, qué condición espera todo lo que falta. */
data class DownloadActivity(val running: Boolean, val needsWifi: Boolean = false, val needsCharger: Boolean = false)

/** Descarga en segundo plano (respeta "solo con Wi-Fi"). */
interface Downloader {
    /** Lo que de verdad pasa con la cola: "en espera" en la base no dice si falta el Wi-Fi, el cargador o solo el turno. */
    val activity: Flow<DownloadActivity> get() = flowOf(DownloadActivity(running = true))

    /** Canciones (su título) cuyo cambio de formato no se logró: siguen con el archivo que ya tenían. */
    val formatFailures: Flow<String> get() = emptyFlow()

    /** Los formatos elegidos que esperan, bajan o no se lograron (ver [versionDownloads]). */
    val formatRequests: Flow<List<FormatRequest>> get() = flowOf(emptyList())

    /** [preferred]: el formato que se eligió en "opciones de calidad"; si ya no está, se usa el perfil de descarga. */
    suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate? = null)

    /** Lo que "Sin conexión" baja solo: como [enqueue], pero con "Solo mientras carga" espera al cargador. */
    suspend fun enqueueAutomatic(tracks: List<Track>) = enqueue(tracks)

    /** Cambió "solo con Wi-Fi" o "solo mientras se carga": lo que ya esperaba en la cola sigue las reglas nuevas. */
    suspend fun applyRules() = Unit

    /** Lo que quedó "Bajando" o "En espera" sin nadie que lo baje pasa a fallido, para poder reintentarlo. */
    suspend fun repair() = Unit

    /** Cancela si está en curso y borra el archivo. "Sin conexión" no la vuelve a bajar sola. */
    suspend fun remove(track: Track)

    /** [remove] de varias a la vez. */
    suspend fun remove(tracks: List<Track>) = tracks.forEach { remove(it) }
}

/**
 * Si se puede usar la red para escuchar en línea: hay conexión con internet y el usuario no activó
 * "Solo descargadas". Sin red, lo que no está en el teléfono se atenúa y se salta.
 */
interface NetworkStatus {
    val canStream: StateFlow<Boolean>

    /** "Solo descargadas" está encendido: no se escucha en línea por decisión del usuario, no por falta de red. */
    val downloadedOnly: StateFlow<Boolean> get() = MutableStateFlow(false)

    /** Red de pago por uso (datos móviles): la calidad "Automática" baja a Equilibrada. */
    val isMetered: StateFlow<Boolean>

    /**
     * Un valor nuevo cada vez que el teléfono pasa a otra red (de datos a Wi-Fi o a otra Wi-Fi), empezando por la de
     * ahora. Las direcciones de YouTube sirven solo desde la conexión con que se pidieron.
     */
    val networkChanges: Flow<Long> get() = emptyFlow()
}

/** Estado de cada proveedor para la pantalla Diagnóstico. */
interface ProviderDiagnostics {
    fun observe(): Flow<List<ProviderStatus>>
}

/** AcoustID (con la clave del usuario): qué canción es una huella acústica. */
interface TagLookup {
    /** false sin clave de AcoustID o en un dispositivo no confiable. */
    suspend fun available(): Boolean

    /** Coincidencias de mayor a menor puntaje; vacío si no se reconoce. Lanza IOException sin red. */
    suspend fun lookup(fingerprint: AcousticFingerprint): List<TagSuggestion>
}
