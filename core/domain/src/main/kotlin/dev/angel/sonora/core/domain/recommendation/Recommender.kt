package dev.angel.sonora.core.domain.recommendation

import dev.angel.sonora.core.domain.model.AcousticFingerprint
import dev.angel.sonora.core.domain.model.AnalysisProgress
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TagSuggestion
import dev.angel.sonora.core.domain.model.TasteCluster
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.TasteSummary
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId
import kotlinx.coroutines.flow.Flow

/** Analiza una canción en el teléfono (motor en Rust). */
interface AudioAnalyzer {
    /** Versión de las características: lo analizado con otra se vuelve a analizar. */
    val version: Int

    suspend fun analyze(track: Track): AnalysisResult
}

sealed interface AnalysisResult {
    data class Done(val features: TrackFeatures) : AnalysisResult

    /** [permanent]: no tiene sentido reintentar (formato sin decodificador, archivo demasiado corto). */
    data class Failed(val reason: String, val permanent: Boolean) : AnalysisResult
}

/** Programa el análisis en segundo plano (cargando y con el teléfono en reposo) o ya mismo. */
interface AnalysisScheduler {
    fun schedulePeriodic()

    /** [retryFailed]: el usuario lo pidió ("Analizar ahora"), así que se reintentan también las que fallaron. */
    fun runNow(retryFailed: Boolean = false)
}

/** Construye índices de vectores (motor en Rust). */
interface VectorEngine {
    /** [vectors]: características crudas, todas de la misma dimensión. */
    fun index(vectors: List<FloatArray>): VectorSpace
}

/**
 * Espacio normalizado de la biblioteca. Las posiciones son las de la lista con que se construyó; los vectores que
 * devuelve ya están estandarizados y con norma 1, así que el producto punto es el coseno.
 */
interface VectorSpace : AutoCloseable {
    val size: Int
    fun normalize(raw: FloatArray): FloatArray
    fun vector(index: Int): FloatArray
    fun scores(query: FloatArray): FloatArray
    fun weightedMean(indices: IntArray, weights: FloatArray): FloatArray
    fun cluster(indices: IntArray, weights: FloatArray, kMin: Int, kMax: Int, seed: Long): Clusters

    /** Posiciones dentro de [candidates] en el orden elegido. */
    fun mmr(candidates: IntArray, relevance: FloatArray, lambda: Float, count: Int): IntArray
}

class Clusters(val centroids: List<FloatArray>, val weights: FloatArray, val assignments: IntArray)

/** Características guardadas (Room). */
interface TrackFeaturesStore {
    suspend fun all(): List<TrackFeatures>
    suspend fun get(id: TrackId): TrackFeatures?
    suspend fun put(features: TrackFeatures)

    /** Canciones locales o descargadas sin analizar con [version] y que no fallaron ya [maxAttempts] veces. */
    suspend fun pending(version: Int, maxAttempts: Int, limit: Int): List<Track>

    /** Canciones en línea que ya sonaron, sin descargar y sin analizar (plan: "la primera vez que suena"). */
    suspend fun pendingPlayedOnline(version: Int, maxAttempts: Int, limit: Int): List<Track>

    /** [permanent]: no se volverá a intentar con esta versión (formato sin decodificador, archivo corto). */
    suspend fun markFailed(id: TrackId, version: Int, permanent: Boolean)

    /**
     * Cuenta un intento antes de llamar al motor nativo. Si un archivo dañado lo hace abortar, el proceso muere sin
     * llegar a [markFailed]: sin esta marca, la misma canción se pedía primero en cada ejecución y la app se cerraba en
     * bucle. Con ella, tras `maxAttempts` cierres deja de pedirse. [put] borra la marca si el análisis sale bien.
     */
    suspend fun markAttempt(id: TrackId, version: Int)
    suspend fun clearFailures()
    fun observeProgress(version: Int, maxAttempts: Int): Flow<AnalysisProgress>
}

/** Señales del historial que alimentan el perfil. */
interface SignalStore {
    suspend fun playEvents(sinceMs: Long): List<PlayEvent>
    suspend fun feedback(): Map<TrackId, Pair<Feedback, Long>>

    /** Primera vez que se agregó a una lista, por canción. */
    suspend fun playlistAdds(): Map<TrackId, Long>
    suspend fun downloads(): Map<TrackId, Long>
    fun observePlayEventCount(): Flow<Int>
    suspend fun clearHistory()
}

/** Perfil, semillas de arranque en frío y estado del bandido (Room). */
interface TasteStore {
    suspend fun clusters(): List<TasteCluster>
    suspend fun replaceClusters(clusters: List<TasteCluster>)
    fun observeClusters(): Flow<List<TasteCluster>>
    fun observeSeeds(): Flow<List<TasteSeed>>
    suspend fun seeds(): List<TasteSeed>
    suspend fun setSeeds(seeds: List<TasteSeed>)

    /** Parámetros beta (éxitos + 1, fallos + 1) de cada brazo del bandido. */
    suspend fun banditArms(): Map<String, Pair<Float, Float>>
    suspend fun updateArm(arm: String, success: Boolean)

    /** Recuerda qué se recomendó, con qué brazo y por qué (para premiar o castigar y para explicarlo). */
    suspend fun recordServed(served: List<ServedRecommendation>)
    suspend fun served(id: TrackId): ServedRecommendation?

    /** Lo recomendado desde [sinceMs], para rotar Inicio y mostrar algo al abrir mientras responden los catálogos. */
    suspend fun servedSince(sinceMs: Long): List<ServedRecommendation>
    suspend fun clearAll()
}

data class ServedRecommendation(val trackId: TrackId, val arm: String, val reason: RecommendationReason, val servedAtMs: Long)

// Una función por cosa que la app pide al recomendador; partirla obligaría a cada pantalla a pedir varias interfaces.
@Suppress("TooManyFunctions")
interface Recommender {
    fun observeHome(): Flow<HomeRecommendations>

    /** Recalcula grupos de gusto e Inicio (tras analizar, o cuando el usuario lo pide). */
    suspend fun refresh()

    /**
     * Deslizar para actualizar en Inicio: como [refresh], pero sin el cambio "poco a poco" de Selecciones rápidas: lo que
     * no se había mostrado va primero, así se ve algo distinto.
     */
    suspend fun refreshNow() = refresh()

    /** "No recomendar a este artista": deja de salir en Inicio, mixes y radios (y se rehace Inicio sin él). */
    suspend fun blockArtist(artist: String) = Unit

    /** Radio a partir de una canción: parecidas, con transiciones suaves de tempo y tonalidad. */
    suspend fun radio(seed: Track): Mix

    /**
     * Radio de un artista (mejora 5.2 de la IA): canciones de artistas parecidos, con como mucho 1 de cada 3 del propio
     * artista. Sin IA, con lo que dé internet; vacía si no hay nada.
     */
    suspend fun artistRadio(artist: String): Mix = Mix("artist-radio", MixKind.ARTIST_RADIO, artist, emptyList())

    /**
     * "Sugerir canciones" para una playlist (mejora 5.3): canciones que encajan con [tracks] y no están en ella. null =
     * no se puede (sin IA o menos de 3 canciones de la playlist en el mapa).
     */
    suspend fun playlistSuggestions(name: String, tracks: List<Track>): Mix? = null

    /**
     * Estaciones por idioma (mejora 5.4): los idiomas que pesan en tu historial (ISO 639-3). null = no hay estaciones
     * (sin IA o un modelo sin idiomas).
     */
    suspend fun languageStations(): List<String>? = null

    /** Todos los idiomas que se pueden elegir para una estación; vacío sin IA. */
    suspend fun allLanguages(): List<String> = emptyList()

    /** La estación de un idioma ([Mix.label] = el código). */
    suspend fun languageMix(code: String): Mix = Mix("language-$code", MixKind.LANGUAGE, code, emptyList())
    suspend fun mood(mood: Mood): Mix

    /** Premia o castiga el brazo del bandido que recomendó la canción. */
    suspend fun onPlayed(event: PlayEvent)
    suspend fun explain(id: TrackId): RecommendationReason?
    suspend fun saveSeeds(seeds: List<TasteSeed>)
    fun observeSummary(): Flow<TasteSummary>

    /** Borra historial, perfil y semillas (el análisis de audio se conserva: no es personal). */
    suspend fun forgetMe()
}

/** Huella acústica y escritura de etiquetas en los archivos del teléfono (motor nativo). */
interface AudioFingerprinter {
    /** Escucha los primeros 2 minutos. Lanza IOException si no se puede leer. */
    suspend fun fingerprint(track: Track): AcousticFingerprint

    /** Escribe título, artista y álbum en el archivo; el permiso de escritura ya debe estar concedido. */
    suspend fun writeTags(track: Track, tags: TagSuggestion)
}
