package dev.angel.sonora.core.domain.model

/**
 * Lo que el motor de audio midió de una canción (tabla TrackFeatures del plan). [embedding] son características
 * crudas de 64 dimensiones; el índice de vectores las estandariza con toda la biblioteca.
 */
class TrackFeatures(
    val trackId: TrackId,
    val bpm: Float,
    /** 0–1: qué tan marcado y regular es el pulso ("bailabilidad"). */
    val beatStrength: Float,
    /** Tónica: 0 = Do … 11 = Si. */
    val key: Int,
    val major: Boolean,
    val keyConfidence: Float,
    /** 0–1. */
    val energy: Float,
    val loudnessLufs: Float?,
    /** 0–1: brillo (centroide espectral). */
    val brightness: Float,
    val spectralCutoffHz: Float,
    /** Sin pérdida en el papel, pero con el corte de un MP3/AAC: "posible conversión desde MP3". */
    val suspectedLossy: Boolean,
    /** Hi-Res en el papel, sin contenido por encima de ~22 kHz: remuestreado desde CD. */
    val suspectedUpsampled: Boolean,
    val embedding: FloatArray,
    val version: Int,
    val analyzedAtMs: Long,
    /** Automix: primer pulso con sonido (por donde entra la canción). Null en pistas cortas, muy largas o parciales. */
    val mixInMs: Long? = null,
    /** Automix: pulso en que empieza a mezclarse con la siguiente. */
    val mixOutMs: Long? = null,
    /** Automix: duración sugerida del fundido (16 pulsos). */
    val mixFadeMs: Long? = null,
) {
    val camelot: CamelotKey get() = CamelotKey.of(key, major)

    override fun equals(other: Any?): Boolean = other is TrackFeatures &&
        trackId == other.trackId &&
        version == other.version &&
        analyzedAtMs == other.analyzedAtMs &&
        embedding.contentEquals(other.embedding)

    override fun hashCode(): Int = 31 * trackId.hashCode() + embedding.contentHashCode()
}

/**
 * Rueda Camelot: número 1–12 y letra A (menor) o B (mayor). Dos tonalidades mezclan bien si son la misma, el
 * número vecino con la misma letra, o el mismo número con la otra letra (relativa mayor/menor).
 */
data class CamelotKey(val number: Int, val major: Boolean) {
    val label: String get() = "$number${if (major) "B" else "A"}"

    fun compatibleWith(other: CamelotKey): Boolean {
        val distance = Math.floorMod(number - other.number, WHEEL).let { minOf(it, WHEEL - it) }
        return (major == other.major && distance <= 1) || (number == other.number)
    }

    companion object {
        private const val WHEEL = 12

        /** Número Camelot de cada tónica (Do = 0) en mayor; la menor relativa comparte número. */
        private val MAJOR = intArrayOf(8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1)
        private val MINOR = intArrayOf(5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10)

        fun of(key: Int, major: Boolean): CamelotKey {
            val index = Math.floorMod(key, WHEEL)
            return CamelotKey(if (major) MAJOR[index] else MINOR[index], major)
        }
    }
}

/** Grupo de gusto (k-means sobre lo que te gusta): centroide en el espacio normalizado del índice. */
class TasteCluster(val id: Int, val centroid: FloatArray, val weight: Float, val label: String, val updatedAtMs: Long) {
    override fun equals(other: Any?): Boolean = other is TasteCluster && id == other.id && centroid.contentEquals(other.centroid)
    override fun hashCode(): Int = 31 * id + centroid.contentHashCode()
}

/** Gusto declarado en el primer uso (arranque en frío). */
data class TasteSeed(val kind: Kind, val value: String) {
    enum class Kind { ARTIST, GENRE }
}

/** Por qué se recomendó una canción (pantalla "Tus datos" y subtítulos de Inicio). */
sealed interface RecommendationReason {
    /** Se parece a uno de tus grupos de gusto (nombrado por sus artistas más escuchados). */
    data class TasteCluster(val label: String) : RecommendationReason

    data class SimilarTo(val title: String, val artist: String) : RecommendationReason

    /** Sigue el ánimo de lo que escuchas ahora. */
    data object Session : RecommendationReason

    /** Lo que sueles oír a esta hora del día. */
    data object TimeOfDay : RecommendationReason

    /** De un artista que te gusta. */
    data class Artist(val name: String) : RecommendationReason

    /** De [name], que la gente escucha junto con [relatedTo] (uno de tus artistas; ListenBrainz). */
    data class RelatedArtist(val name: String, val relatedTo: String) : RecommendationReason

    /** Exploración: un género vecino a los tuyos. */
    data class Discovery(val genre: String?) : RecommendationReason

    /** Elegido en el primer uso. */
    data class Seed(val value: String) : RecommendationReason

    data object Popular : RecommendationReason

    /** La IA la encontró en su mapa, cerca de lo que escuchas (ADR 0035). */
    data object AiDiscovery : RecommendationReason
}

data class Recommendation(val track: Track, val reason: RecommendationReason, val score: Float)

/** Una lista generada. El texto lo pone la UI según [kind]; [label] es el dato variable (artistas, canción…). */
data class Mix(val id: String, val kind: MixKind, val label: String, val items: List<Recommendation>) {
    val tracks: List<Track> get() = items.map { it.track }
}

/**
 * [AI_DISCOVERIES]: "Descubre con IA" (ADR 0035). [LANGUAGE]: estación de un idioma ([Mix.label] = código ISO 639-3);
 * [SUGGESTIONS]: "Sugerir canciones" de una playlist ([Mix.label] = su nombre); [ARTIST_RADIO]: radio de un artista.
 */
enum class MixKind {
    FOR_YOU,
    CLUSTER,
    SIMILAR_TO,
    DISCOVERIES,
    RADIO,
    MOOD,
    SUPERMIX,
    REPLAY,
    AI_DISCOVERIES,
    LANGUAGE,
    SUGGESTIONS,
    ARTIST_RADIO,
}

/** Estados de ánimo de Inicio: rangos de energía y tempo (la tabla misma es la configuración). */
@Suppress("MagicNumber")
enum class Mood(val minEnergy: Float, val maxEnergy: Float, val minBpm: Float, val maxBpm: Float) {
    ENERGY(0.65f, 1f, 110f, 200f),
    CHILL(0f, 0.45f, 60f, 110f),
    FOCUS(0.2f, 0.55f, 70f, 125f),
    PARTY(0.6f, 1f, 115f, 135f),
    ;

    fun matches(features: TrackFeatures): Boolean = features.energy in minEnergy..maxEnergy &&
        (features.bpm <= 0f || features.bpm in minBpm..maxBpm || features.bpm * 2 in minBpm..maxBpm)
}

/** Lo que muestra Inicio. Vacío en un arranque en frío sin biblioteca analizada ni semillas. */
data class HomeRecommendations(
    val forYou: Mix? = null,
    val clusterMixes: List<Mix> = emptyList(),
    val similarTo: Mix? = null,
    val discoveries: Mix? = null,
    /** "Descubre con IA": canciones de artistas que no escuchas, cerca de tus gustos en el mapa de la IA. */
    val aiDiscoveries: Mix? = null,
    val needsOnboarding: Boolean = false,
    /** Las últimas que se recomendaron, mientras responden los catálogos; Inicio las reemplaza al llegar las nuevas. */
    val provisional: Boolean = false,
    /** Sin red o sin respuesta de los catálogos: se armaron con lo del teléfono en vez de música en línea. */
    val fromPhone: Boolean = false,
    /**
     * Las próximas Selecciones rápidas ya armadas (al deslizar en Inicio sale la primera al instante). Inicio deja
     * listas sus portadas y sus primeras canciones.
     */
    val upcoming: List<Mix> = emptyList(),
)

/** Progreso del análisis de audio (Tus datos). */
data class AnalysisProgress(val analyzed: Int, val total: Int, val failed: Int) {
    val pending: Int get() = (total - analyzed - failed).coerceAtLeast(0)
}

/** Resumen para "Tus datos": qué sabe la app de ti, todo guardado en el teléfono. */
data class TasteSummary(
    val playEvents: Int,
    val likes: Int,
    val dislikes: Int,
    val clusters: List<TasteCluster>,
    val seeds: List<TasteSeed>,
    val topArtists: List<String>,
    val analysis: AnalysisProgress,
)

/**
 * Verificación de autenticidad de un archivo sin pérdida (plan, "Indicador de calidad"): por el corte espectral que
 * midió el motor de audio. Es una estimación; algunas grabaciones antiguas no tienen agudos por naturaleza.
 */
enum class Authenticity {
    GENUINE,

    /** Corte brusco cerca de 16 kHz: típico de un MP3 de 128 kbps. */
    FROM_LOW_BITRATE_MP3,

    /** Corte brusco cerca de 19–20 kHz: MP3 de 320 kbps o AAC. */
    FROM_HIGH_BITRATE_LOSSY,

    /** Frecuencia Hi-Res sin contenido por encima de ~22 kHz: remuestreado desde calidad CD. */
    UPSAMPLED,
    ;

    val suspicious: Boolean get() = this != GENUINE

    companion object {
        private const val LOW_BITRATE_CUTOFF_HZ = 17_500f

        fun of(features: TrackFeatures): Authenticity = when {
            features.suspectedUpsampled -> UPSAMPLED
            features.suspectedLossy && features.spectralCutoffHz < LOW_BITRATE_CUTOFF_HZ -> FROM_LOW_BITRATE_MP3
            features.suspectedLossy -> FROM_HIGH_BITRATE_LOSSY
            else -> GENUINE
        }
    }
}
