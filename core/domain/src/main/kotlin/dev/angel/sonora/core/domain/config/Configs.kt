package dev.angel.sonora.core.domain.config

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Configuración tipada por área. Cada número que cambia el comportamiento vive aquí y solo aquí
 * (ver "Nada hardcodeado" en el plan). Se inyectan con Hilt, así que las pruebas pueden usar otros valores.
 */
data class LibraryConfig(
    /** Audios más cortos se ignoran (tonos, notas de voz). */
    val minTrackDuration: Duration = 10.seconds,
    /** Espera tras un cambio en MediaStore antes de volver a escanear. */
    val rescanDebounce: Duration = 2.seconds,
    val homeSectionSize: Int = 16,
    /** Canciones tuyas que muestra una búsqueda. */
    val searchResultLimit: Int = 200,
    /** Entre cuántas coincidencias se eligen: el índice las da por orden alfabético, no por parecido. */
    val searchCandidateLimit: Int = 500,
)

data class PlaybackConfig(
    val progressTick: Duration = 500.milliseconds,
    /** Escuchas más cortas no se registran como evento (toques accidentales). */
    val minListenToRecord: Duration = 1.seconds,
    /** Reintentos con el siguiente plan cuando una canción en línea falla a mitad de reproducción. */
    val maxStreamRecoveries: Int = 3,
    /**
     * Audio en el búfer antes de empezar a sonar. ExoPlayer espera 2.5 s por defecto; con 150 ms un archivo
     * local o una canción ya en caché arranca en cuanto se decodifica el primer bloque.
     */
    val startBuffer: Duration = 150.milliseconds,
    /** Tras quedarse sin búfer (red lenta) se junta un poco más para no cortarse otra vez enseguida. */
    val rebufferBuffer: Duration = 1.seconds,
    val minBuffer: Duration = 15.seconds,
    val maxBuffer: Duration = 50.seconds,
)

/** Cadena de respaldo A–D (ver ADR 0007). */
data class ResilienceConfig(
    val resolveTimeout: Duration = 3.seconds,
    /**
     * Primer intento de cada plan en el proceso: NewPipe descarga y analiza el reproductor de YouTube antes
     * de su primera respuesta, y eso tarda más que una resolución normal.
     */
    val coldStartTimeout: Duration = 10.seconds,
    /** Descargas en segundo plano: nadie espera a que empiece a sonar, así que hay más margen. */
    val backgroundResolveTimeout: Duration = 20.seconds,
    /**
     * Las que se dejan listas por adelantado (las siguientes de la cola, lo de arriba en Inicio): todavía no suenan. Con
     * los 3 s de la que suena, al tocar una de Selecciones rápidas (radio, búsquedas y precarga a la vez) se agotaban,
     * tres seguidas bloqueaban YouTube 30 s y la 2.ª y la 3.ª canción de la radio fallaban.
     */
    val prefetchResolveTimeout: Duration = 10.seconds,
    val failuresToOpenCircuit: Int = 3,
    val circuitCooldown: Duration = 15.minutes,
    /**
     * Si los fallos fueron de la red (tiempo agotado, sin conexión), el proveedor no está roto: con la red lenta de otro
     * teléfono, 15 min de bloqueo dejaban sin sonar todas las canciones en línea. Se vuelve a probar pronto.
     */
    val networkCooldown: Duration = 30.seconds,
    val prefetchAhead: Int = 2,
    /** La URL se renueva si le queda menos que esto antes de caducar. */
    val renewBeforeExpiry: Duration = 5.minutes,
    /** Ventana del puntaje y del Diagnóstico. */
    val healthWindow: Duration = 24.hours,
    /** Latencia con la que el término de latencia del puntaje llega a 0. */
    val worstLatency: Duration = 3.seconds,
    val successWeight: Double = 0.6,
    val latencyWeight: Double = 0.3,
    val qualityWeight: Double = 0.1,
    /** Plan D: diferencia máxima de duración para aceptar la misma canción en otra fuente. */
    val fallbackDurationTolerance: Duration = 3.seconds,
)

data class StreamingConfig(
    val searchLimitPerSource: Int = 20,
    val trendingLimit: Int = 30,
    /** Sugerencias al escribir: pocas y rápidas, si no, se queda con el historial. */
    val suggestionLimit: Int = 6,
    val suggestionTimeoutMs: Long = 1_500,
    val requestTimeout: Duration = 10.seconds,
    /** Internet Archive tarda más (buscar y leer varios discos pasó de 10 s): nadie más espera por él. */
    val archiveTimeout: Duration = 20.seconds,
    /** Nombre con que la app se identifica ante Audius (lo pide su API). */
    val audiusAppName: String = "Surco",
    val audiusApiUrl: String = "https://api.audius.co",
    val jamendoApiUrl: String = "https://api.jamendo.com/v3.0",
    /** Client ID incluido al compilar (`secrets.properties`); el escrito en Ajustes tiene prioridad. */
    val jamendoBuiltInClientId: String = "",
    val archiveSearchUrl: String = "https://archive.org/advancedsearch.php",
    val archiveMetadataUrl: String = "https://archive.org/metadata",
    val archiveDownloadUrl: String = "https://archive.org/download",
    val archiveImageUrl: String = "https://archive.org/services/img",
    /** Catálogo propio con `GET /v1/search` y `GET /v1/resolve`; se fija al compilar, no lleva credenciales. */
    val ownedFlacCatalogUrl: String = "",
    /** Las pistas en línea que solo se abrieron se borran pasado este tiempo. */
    val orphanRetention: Duration = 7.days,
    /** Tope por descarga: una canción Hi-Res larga ronda los 200 MB; más que esto no es una canción. */
    val maxDownloadBytes: Long = 629_145_600L, // 600 MB
    /** Espacio libre que las descargas nunca usan ("nunca llenar el teléfono"). */
    val downloadReserveBytes: Long = 524_288_000L, // 500 MB
    /** MusicBrainz (nombre → MBID) y ListenBrainz (artistas similares): abiertos y sin clave. */
    val musicBrainzApiUrl: String = "https://musicbrainz.org/ws/2",
    val listenBrainzLabsUrl: String = "https://labs.api.listenbrainz.org",
    /** AcoustID (huellas acústicas, metadatos de MusicBrainz). */
    val acoustIdApiUrl: String = "https://api.acoustid.org/v2/lookup",
    /** Clave de aplicación incluida al compilar (`secrets.properties`); la escrita en Ajustes tiene prioridad. */
    val acoustIdBuiltInKey: String = "",
    /** Modelo de similitud de ListenBrainz (sesiones de escucha de su comunidad). */
    val similarArtistsAlgorithm: String = "session_based_days_7500_session_300_contribution_5_threshold_10_limit_100_filter_True_skip_30",
    /** MusicBrainz pide como máximo una consulta por segundo. */
    val musicBrainzMinInterval: Duration = 1100.milliseconds,
    /** Puntaje mínimo (0–100) para aceptar que el artista de MusicBrainz es el que buscamos. */
    val musicBrainzMinScore: Int = 90,
    /** "Buscar carátulas": Deezer primero (50 consultas cada 5 s) y la búsqueda de iTunes (~20 por minuto) si no la tiene. */
    val deezerApiUrl: String = "https://api.deezer.com",
    val itunesSearchUrl: String = "https://itunes.apple.com/search",
    /**
     * "YouTube directo": la API interna de YouTube con el cliente de su app para creadores (IOS_PRODUCER), que entrega el
     * audio sin "poToken". Si YouTube deja de aceptar esta versión, se actualiza aquí (la que usa yt-dlp en su cliente
     * "ios_producer" es una buena referencia).
     */
    val innerTubePlayerUrl: String = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false",
    val innerTubeIosVersion: String = "0.147.945",
    val innerTubeIosDevice: String = "iPhone16,2",
    val innerTubeIosOs: String = "18.3.2.22D82",
    val innerTubeIosAgentOs: String = "18_3_2",
    /** Plan B automático: lista oficial de servidores públicos de Invidious y unos conocidos por si no responde. */
    val invidiousInstancesUrl: String = "https://api.invidious.io/instances.json?sort_by=health",
    val invidiousFallback: List<String> = listOf("https://yt.chocolatemoo53.com", "https://inv.nadeko.net", "https://invidious.nerdvpn.de"),
    /** Política de fuentes firmada (tools/politica-fuentes): sin archivo publicado, todo sigue igual. */
    val sourcePolicyUrl: String = "https://raw.githubusercontent.com/angelarzu2003/sonora-releases/main/source-policy.json",
    val sourcePolicyPublicKey: String = "584dw4EhA45H9kCExAJf6SSwDpq3l+U0gtv9T4bdmHI=",
    /**
     * SHA-256 (base64) de la llave pública ML-DSA-87, la segunda firma. La imprime `PoliticaFuentes.java
     * generar-llave-cuantica`. Vacía = solo se comprueba la Ed25519; con ella se exigen las dos (ADR 0044): antes de publicar
     * esa versión hay que volver a firmar la política y los modelos ya publicados.
     */
    val sourcePolicyMlDsaKeySha256: String = "",
    val sourcePolicyRefresh: Duration = 12.hours,
    /** Título y canal de un video por su id (archivos de y2mate): público y sin clave. */
    val youtubeOembedUrl: String = "https://www.youtube.com/oembed",
    /** Pausa entre canciones para no pasar los límites de esos catálogos. */
    val artworkLookupInterval: Duration = 250.milliseconds,
    /**
     * "Mejorar calidad": de que empieza una canción a que empieza la siguiente. A quien no inicia sesión YouTube le admite
     * unas 1000 peticiones de reproductor por hora (wiki de yt-dlp); si se pasan, bloquea la conexión un rato y deja de sonar
     * la música en línea. Con una por canción son unas 600, y queda lugar para lo que se esté escuchando.
     */
    val qualityLookupInterval: Duration = 6.seconds,
    /** Lo mismo con las que ya están en calidad Alta: por ellas no se pregunta en YouTube y van por su lado. */
    val losslessLookupInterval: Duration = 1.seconds,
    /** Lo que se espera a que vuelva la red antes de dejar la búsqueda para más tarde. */
    val qualityReconnectWait: Duration = 1.minutes,
)

/** Motor de recomendación (sección "Motor de recomendación" del plan). */
data class RecommenderConfig(
    /** Vida media del peso de una señal: lo de hace 30 días cuenta la mitad. */
    val signalHalfLife: Duration = 30.days,
    val minClusters: Int = 3,
    val maxClusters: Int = 8,
    /** Canciones de la sesión que sigue la media móvil exponencial. */
    val sessionSize: Int = 10,
    /** Pausa más larga que esto termina la sesión. */
    val sessionGap: Duration = 30.minutes,
    /** Peso de la canción más reciente en la media de sesión. */
    val sessionAlpha: Float = 0.3f,
    /** Escuchas analizadas en una franja horaria para usar su perfil cuando no hay sesión en curso. */
    val minTimeOfDayPlays: Int = 5,
    /** Parte de cada lista que viene de géneros vecinos (exploración). */
    val explorationRate: Float = 0.1f,
    /** Lo que sonó hace menos de esto se penaliza. */
    val recentPenaltyWindow: Duration = 48.hours,
    val recentPenalty: Float = 0.3f,
    /** Mismo artista más de estas veces seguidas se penaliza. */
    val maxSameArtistInARow: Int = 2,
    /** MMR: 1 = solo relevancia, 0 = solo diversidad. */
    val mmrLambda: Float = 0.7f,
    /** Radio y mixes: transiciones con tempo dentro de ±8 % y tonalidad compatible en la rueda Camelot. */
    val bpmTolerance: Float = 0.08f,
    val mixSize: Int = 25,
    val maxClusterMixes: Int = 4,
    val remoteCandidatesPerQuery: Int = 20,
    /** Artistas por los que se busca música en línea en cada actualización (la mitad con datos móviles). */
    val seedArtists: Int = 6,
    /** Canciones de tu historial de las que se piden "a continuación" (la plataforma sugiere qué sigue). */
    val seedTracks: Int = 6,
    /** Tope por artista en una lista en línea; solo se rebasa si no alcanza para llenarla. */
    val maxPerArtist: Int = 3,
    /** Parte de "Para ti" que puede ser música en línea que ya sonó; lo demás es nuevo. */
    val reheardShare: Float = 0.2f,
    /** Lo más corto y lo más largo que se recomienda: fuera quedan avances y recopilaciones de horas. */
    val minRecommendedDuration: Duration = 60.seconds,
    /** Más de 10 minutos casi nunca es una canción en YouTube (entrevistas, sesiones, mezclas). */
    val maxRecommendedDuration: Duration = 10.minutes,
    /** Lo recomendado se recuerda este tiempo: Inicio lo muestra al abrir mientras responden los catálogos. */
    val servedMemory: Duration = 7.days,
    /** Lo que se recomendó hace menos de esto y no se tocó baja de puesto, para que Inicio se renueve. */
    val servedFatigueWindow: Duration = 3.days,
    val servedFatiguePenalty: Float = 0.2f,
    /** Canciones analizadas por ejecución del trabajo en segundo plano (luego sigue en la próxima). */
    val analysisBatchSize: Int = 40,
    /** Fallos seguidos que se toleran antes de dar por imposible el análisis de una canción. */
    val analysisMaxAttempts: Int = 2,
    /** Canciones en línea ya escuchadas que se analizan por ejecución (bajando ~45 s de cada una, sin datos móviles). */
    val onlineAnalysisPerRun: Int = 20,
    /** Pesos base de la fórmula de ranking (los ajusta el bandido multibrazo). */
    val baseWeights: RankWeights =
        RankWeights(longTerm = 0.45f, session = 0.30f, popularity = 0.10f, novelty = 0.15f, ia = 0.35f, mood = 0.30f),
)

/**
 * score = largo·sim_largo + sesión·sim_sesión + popularidad·pop + novedad·nov + ia·sim_ia − penalizaciones. [ia] es el
 * peso de la IA de recomendaciones (ADR 0035): solo cuenta cuando hay puntajes de la IA. [mood] pesa cuánto encaja una
 * canción con el ánimo pedido según AcousticBrainz (mejora B): solo en las mezclas por ánimo y con el modelo nuevo.
 */
data class RankWeights(
    val longTerm: Float,
    val session: Float,
    val popularity: Float,
    val novelty: Float,
    val ia: Float = 0f,
    val mood: Float = 0f,
)
