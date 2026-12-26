package dev.angel.sonora.core.domain.model

enum class ThemeMode {
    DARK,
    LIGHT,

    /** Rosa pastel con su combinación elegida ([AppSettings.pastelPalette]); ignora Material You. */
    PINK,
    SYSTEM,
}

/** Cuánto esfuerzo gráfico hace la app. */
enum class PerformanceMode {
    /** Modo Eco solo en teléfonos con poca memoria. */
    AUTO,

    /** Sin vidrio, desenfoques ni transiciones; el análisis de audio espera a que el teléfono cargue. */
    ECO,

    /** Todos los efectos aunque el teléfono sea modesto. */
    FULL,
    ;

    fun ecoActive(lowEndDevice: Boolean): Boolean = this == ECO || (this == AUTO && lowEndDevice)
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val performanceMode: PerformanceMode = PerformanceMode.AUTO,
    /**
     * Frecuencia de pantalla pedida para la app: una de las de la pantalla ([RefreshRates]); [REFRESH_RATE_MAX] (de
     * versiones anteriores) = la más alta que tenga. Si la pantalla no llega a ese valor se usa la más cercana.
     */
    val refreshRateHz: Int = DEFAULT_REFRESH_RATE,
    val dynamicColor: Boolean = false,
    /** Combinación del tema Rosa (id de la paleta) o "custom" para [customColor]. */
    val pastelPalette: String = DEFAULT_PASTEL_PALETTE,
    /** Color elegido en la rueda (ARGB) para la paleta "custom". */
    val customColor: Int? = null,
    /** 0 = sin fundido (reproducción sin pausas). Máximo [MAX_CROSSFADE_SECONDS]. */
    val crossfadeSeconds: Int = 0,
    /** Automix tipo DJ (plan, Fase 5): mezcla en los puntos que detectó el análisis e iguala el tempo. */
    val automix: Boolean = false,
    /** Quita el silencio de antes de la primera nota y el de después de la última. */
    val skipSilence: Boolean = false,
    /** Barras que siguen la música sobre la portada del reproductor (extra del plan). */
    val visualizer: Boolean = false,
    /** Sin arrastrar canciones en listas, "Me gusta" y la cola; se mueven desde el menú ⋮. */
    val reorderLocked: Boolean = false,
    /** Ajustes → Videos: ver videos de YouTube; agrega un botón en Inicio. */
    val hiddenVideos: Boolean = false,
    /** En los videos, saltar patrocinios, autopromoción y "suscríbete" marcados en SponsorBlock. */
    val skipSponsors: Boolean = true,
    /** Videos: al apagar la pantalla o salir, sigue sonando el audio (con notificación) en vez de pausar. */
    val videoBackgroundAudio: Boolean = false,
    /** Carpeta (URI de árbol con permiso guardado) para la copia semanal de Me gusta y listas; null = apagada. */
    val autoBackupFolder: String? = null,
    /** Ya se ofreció recuperar un respaldo (solo se pregunta una vez, al iniciar desde cero). */
    val restoreOffered: Boolean = false,
    /** Ya se pidió acceso a la música al entrar: si dijo que no, se puede dar desde Biblioteca → Carpetas. */
    val phoneAccessAsked: Boolean = false,
    /** Ya se pidió "Acceso a todos los archivos" para la carpeta Sonora/ (ADR 0029), dijera lo que dijera. */
    val dataFolderAsked: Boolean = false,
    /** Lo elegido en Ajustes sobre las descargas en Surco/; null = sin tocar (ver [downloadsShared]). */
    val downloadsInSonoraFolder: Boolean? = null,
    /**
     * El historial de escuchas (con fecha y hora) también va a la carpeta Surco. Otras apps con acceso a archivos pueden
     * leer esa carpeta: el usuario puede dejarlo fuera y quedan solo Me gusta, listas y ajustes.
     */
    val historyInDataFolder: Boolean = true,
    /** Carpetas (rutas relativas de MediaStore) que el usuario quitó de la biblioteca. */
    val excludedFolders: Set<String> = emptySet(),
    /** Carpetas de música elegidas en el selector del sistema (URIs de árbol con permiso guardado). */
    val musicFolders: Set<String> = emptySet(),
    val streaming: StreamingSettings = StreamingSettings(),
    val audio: AudioEffectsSettings = AudioEffectsSettings(),
    val recommendations: RecommendationSettings = RecommendationSettings(),
) {
    /** Las descargas van a la carpeta visible, salvo que se haya apagado o que se pidieran cifradas. */
    val downloadsShared: Boolean get() = downloadsInSonoraFolder ?: !streaming.encryptDownloads

    companion object {
        const val MAX_CROSSFADE_SECONDS = 12
        const val DEFAULT_REFRESH_RATE = 120
        const val REFRESH_RATE_MAX = 0
        const val DEFAULT_PASTEL_PALETTE = "bubblegum"
    }
}

/** Recomendaciones y privacidad ("Tus datos"). */
data class RecommendationSettings(
    /** No se registran escuchas nuevas (el perfil se queda como está). */
    val historyPaused: Boolean = false,
    /** El usuario ya eligió sus gustos o saltó la pantalla de bienvenida. */
    val onboardingDone: Boolean = false,
    /**
     * Con qué fuentes se armaron los mixes guardados. Si las fuentes mejoran (2.0.13: la radio de YouTube Music en vez de
     * los "relacionados", que traían noticias), los mixes se rehacen de cero una vez en vez de cambiar poco a poco.
     */
    val mixSources: Int = 0,
    /** Estaciones por idioma que el usuario agregó a mano en Inicio (ISO 639-3), además de las de su historial. */
    val languages: List<String> = emptyList(),
)

/**
 * Fuentes en línea. Las claves y direcciones las escribe el usuario en Ajustes y se guardan cifradas;
 * nunca van en el código ni en el APK.
 */
data class StreamingSettings(
    val audiusEnabled: Boolean = true,
    val jamendoEnabled: Boolean = true,
    /** Internet Archive: música Creative Commons y conciertos, sin clave. */
    val archiveEnabled: Boolean = true,
    /** Dirección HTTPS del catálogo FLAC propio. Vacía = la fuente no participa en las búsquedas. */
    val ownedFlacCatalogUrl: String = "",
    /** Se obtiene gratis en devportal.jamendo.com. Sin él, Jamendo queda apagado. */
    val jamendoClientId: String = "",
    /** Clave de aplicación de AcoustID (opcional): "Corregir etiquetas" con la huella acústica. */
    val acoustIdKey: String = "",
    val youtubeEnabled: Boolean = true,
    val newPipeEnabled: Boolean = true,
    /** Servicio yt-dlp propio (Plan B), por ejemplo https://mi-pc.tailnet.ts.net. Vacío = apagado. */
    val ytDlpUrl: String = "",
    val ytDlpToken: String = "",
    /**
     * Huellas SHA-256 (SPKI, base64) de la cadena de certificados del servicio yt-dlp, fijadas la primera vez que
     * respondió (plan: "pinning de clave pública hacia tu servicio del Plan B, con un pin de respaldo").
     */
    val ytDlpPins: Set<String> = emptySet(),
    /** Sin servicio propio, el Plan B usa servidores públicos de voluntarios: ven qué canción se pide. */
    val publicServersAllowed: Boolean = true,
    /** Plan C: pedir el audio directo a YouTube como la app de iPhone. */
    val innerTubeEnabled: Boolean = true,
    val downloadOnWifiOnly: Boolean = true,
    /** "Solo descargadas": no usa la red para escuchar aunque haya conexión (ahorra datos). */
    val offlineMode: Boolean = false,
    val cacheSizeMb: Int = DEFAULT_CACHE_MB,
    /** Tope de lo que ocupan las descargas, en MB; 0 = sin límite (solo se respeta la reserva de espacio libre). */
    val downloadLimitMb: Int = 0,
    /** Calidad al escuchar en línea (Automática: Alta con Wi-Fi, Equilibrada con datos). */
    val streamQuality: QualityProfile = QualityProfile.AUTO,
    /** Calidad de las descargas, independiente de la del streaming. */
    val downloadQuality: QualityProfile = QualityProfile.MAX,
    /** Cifrar las nuevas descargas (Tink); apagado por defecto: gasta algo de batería en archivos Hi-Res. */
    val encryptDownloads: Boolean = false,
    /** "Sin conexión": mantener descargadas tus más escuchadas, tus Me gusta y estas listas (se bajan solas). */
    val keepTopPlayed: Boolean = false,
    val keepLiked: Boolean = false,
    val keepPlaylists: Set<Long> = emptySet(),
    /** Lo que "Sin conexión" baja solo espera a que el teléfono esté cargando (lo que se descarga a mano no espera). */
    val keepWhileCharging: Boolean = false,
    /** Descargas que el usuario borró: "Sin conexión" no las vuelve a bajar hasta que las pida o encienda algo de nuevo. */
    val keepExcept: Set<Long> = emptySet(),
) {
    val jamendoReady: Boolean get() = jamendoEnabled && jamendoClientId.isNotBlank()
    val ownedFlacCatalogReady: Boolean get() = ownedFlacCatalogUrl.startsWith("https://")

    /** Sin credenciales ni direcciones: si alguna vez se registra, no se filtran (hallazgo de MobSF, ADR 0011). */
    override fun toString(): String =
        "StreamingSettings(youtube=$youtubeEnabled, newPipe=$newPipeEnabled, audius=$audiusEnabled, jamendo=$jamendoEnabled, " +
            "archive=$archiveEnabled, " +
            "catalogoFlac=${ownedFlacCatalogUrl.isNotBlank()}, " +
            "ytDlp=${ytDlpUrl.isNotBlank()}, innerTube=$innerTubeEnabled, " +
            "acoustId=${acoustIdKey.isNotBlank()}, " +
            "offline=$offlineMode, stream=$streamQuality, download=$downloadQuality, credenciales=ocultas)"

    companion object {
        /**
         * Caché de lo escuchado en línea (repetir una canción no gasta datos). 512 MB son ~120 canciones recientes;
         * antes 1 GB, que en teléfonos con poco espacio se notaba. Quien eligió otro tamaño lo conserva.
         */
        const val DEFAULT_CACHE_MB = 512
        val CACHE_SIZES_MB = listOf(256, 512, 1024, 2048)
        val DOWNLOAD_LIMITS_MB = listOf(0, 1024, 2048, 5120, 10240, 20480)
    }
}

/** Presets del ecualizador (ganancias en dB por banda, de 31 Hz a 16 kHz). */
enum class EqPreset(val gainsDb: List<Float>) {
    FLAT(FLAT_GAINS),
    BASS(BASS_GAINS),
    TREBLE(TREBLE_GAINS),
    VOCAL(VOCAL_GAINS),
    ROCK(ROCK_GAINS),
    ELECTRONIC(ELECTRONIC_GAINS),
    ACOUSTIC(ACOUSTIC_GAINS),
    CLASSICAL(CLASSICAL_GAINS),
    CUSTOM(FLAT_GAINS),
}

private val FLAT_GAINS = List(EqBands.COUNT) { 0f }
private val BASS_GAINS = listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f)
private val TREBLE_GAINS = listOf(0f, 0f, 0f, 0f, 0f, 1f, 2f, 4f, 5f, 6f)
private val VOCAL_GAINS = listOf(-2f, -2f, -1f, 0f, 2f, 4f, 4f, 2f, 0f, -1f)
private val ROCK_GAINS = listOf(4f, 3f, 2f, 0f, -1f, -1f, 1f, 2f, 3f, 4f)
private val ELECTRONIC_GAINS = listOf(5f, 4f, 1f, 0f, -2f, 1f, 0f, 1f, 4f, 5f)
private val ACOUSTIC_GAINS = listOf(3f, 3f, 2f, 1f, 1f, 1f, 2f, 2f, 2f, 1f)
private val CLASSICAL_GAINS = listOf(3f, 2f, 1f, 0f, 0f, 0f, -1f, 1f, 2f, 3f)

/** Bandas del ecualizador de 10 bandas (centros en Hz) y sus límites. */
object EqBands {
    const val COUNT = 10
    val CENTERS_HZ = listOf(31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000)
    const val MIN_DB = -12f
    const val MAX_DB = 12f
}

/**
 * Ecualizador y normalización (plan: "Audio de alta calidad"). Se aplican en coma flotante sobre la salida,
 * sin bajar la resolución del archivo; con salida bit-perfect se desactivan solos.
 */
data class AudioEffectsSettings(
    val equalizerEnabled: Boolean = false,
    val preset: EqPreset = EqPreset.FLAT,
    /** Ganancias por banda; con un preset distinto de CUSTOM son las del preset. */
    val gainsDb: List<Float> = EqPreset.FLAT.gainsDb,
    /** Preamplificación negativa para que subir bandas no sature. */
    val preampDb: Float = 0f,
    /** ReplayGain (etiquetas del archivo) para que no haya saltos de volumen entre canciones. */
    val normalizeVolume: Boolean = true,
    /** Android 14+ con DAC USB: el audio sale sin mezclar, remuestrear ni efectos. */
    val bitPerfectUsb: Boolean = false,
    /**
     * Ahorro de batería (plan, Optimizaciones: "audio offload"): el chip de audio decodifica con la CPU dormida. Solo se
     * usa sin ecualizador ni normalización, que no funcionan sobre audio descargado al chip.
     */
    val batteryOffload: Boolean = false,
    /** Qué pedirles a los audífonos Bluetooth vinculados cada vez que se conectan. */
    val bluetoothQuality: BluetoothQuality = BluetoothQuality.MAX,
) {
    val offloadActive: Boolean get() = batteryOffload && !equalizerEnabled && !normalizeVolume
}
