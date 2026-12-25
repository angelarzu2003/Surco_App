package dev.angel.sonora.core.testing

import dev.angel.sonora.core.domain.model.AnalysisProgress
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.IntegrityReport
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SignatureState
import dev.angel.sonora.core.domain.model.TasteCluster
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.TasteSummary
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.AnalysisResult
import dev.angel.sonora.core.domain.recommendation.AudioAnalyzer
import dev.angel.sonora.core.domain.recommendation.Clusters
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.recommendation.ServedRecommendation
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import dev.angel.sonora.core.domain.recommendation.VectorEngine
import dev.angel.sonora.core.domain.recommendation.VectorSpace
import dev.angel.sonora.core.domain.repository.ArtistGenreSource
import dev.angel.sonora.core.domain.repository.ArtistGenreStore
import dev.angel.sonora.core.domain.repository.artistGenreKey
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.core.domain.streaming.SimilarArtistsSource
import java.io.File
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** Características de prueba con un embedding dado (el resto, valores neutros). */
fun testFeatures(
    id: Long,
    embedding: FloatArray,
    bpm: Float = 120f,
    key: Int = 0,
    major: Boolean = true,
    energy: Float = 0.5f,
    version: Int = 1,
) = TrackFeatures(
    trackId = TrackId(id),
    bpm = bpm,
    beatStrength = 0.5f,
    key = key,
    major = major,
    keyConfidence = 0.8f,
    energy = energy,
    loudnessLufs = -10f,
    brightness = 0.5f,
    spectralCutoffHz = 20_000f,
    suspectedLossy = false,
    suspectedUpsampled = false,
    embedding = embedding,
    version = version,
    analyzedAtMs = 0,
)

/** Índice en Kotlin puro con la misma interfaz que el de Rust (sin estandarizar: solo norma 1). */
class FakeVectorEngine : VectorEngine {
    var closed = 0

    /** Índices construidos (rehacerlo es lo caro). */
    var built = 0

    override fun index(vectors: List<FloatArray>): VectorSpace {
        built++
        return Space(vectors.map(::unit))
    }

    private inner class Space(private val vectors: List<FloatArray>) : VectorSpace {
        override val size: Int = vectors.size
        override fun normalize(raw: FloatArray) = unit(raw)
        override fun vector(index: Int) = vectors[index]
        override fun scores(query: FloatArray) = FloatArray(size) { dot(vectors[it], unit(query)) }

        override fun weightedMean(indices: IntArray, weights: FloatArray): FloatArray {
            val sum = FloatArray(vectors.firstOrNull()?.size ?: 0)
            indices.forEachIndexed { i, index -> vectors[index].forEachIndexed { d, v -> sum[d] += weights[i] * v } }
            return unit(sum)
        }

        /** k = kMin (acotado): centro inicial = los primeros, luego asignación al más cercano. */
        override fun cluster(indices: IntArray, weights: FloatArray, kMin: Int, kMax: Int, seed: Long): Clusters {
            if (indices.isEmpty()) return Clusters(emptyList(), FloatArray(0), IntArray(0))
            val k = kMin.coerceIn(1, indices.size)
            var centroids = indices.take(k).map { vectors[it] }
            var assignments = IntArray(indices.size)
            repeat(ITERATIONS) {
                assignments = IntArray(indices.size) { i -> centroids.indices.maxBy { c -> dot(vectors[indices[i]], centroids[c]) } }
                centroids = centroids.indices.map { c ->
                    val members = indices.indices.filter { assignments[it] == c }
                    if (members.isEmpty()) {
                        centroids[c]
                    } else {
                        weightedMean(
                            members.map {
                                indices[it]
                            }.toIntArray(),
                            FloatArray(members.size) { 1f },
                        )
                    }
                }
            }
            val totals = FloatArray(k).also { t -> assignments.forEachIndexed { i, c -> t[c] += weights[i] } }
            return Clusters(centroids, totals, assignments)
        }

        override fun mmr(candidates: IntArray, relevance: FloatArray, lambda: Float, count: Int): IntArray {
            val chosen = mutableListOf<Int>()
            val remaining = candidates.indices.toMutableList()
            while (chosen.size < count && remaining.isNotEmpty()) {
                val best = remaining.maxBy { c ->
                    val redundancy = chosen.maxOfOrNull { dot(vectors[candidates[c]], vectors[candidates[it]]) } ?: 0f
                    lambda * relevance[c] - (1 - lambda) * redundancy
                }
                remaining.remove(best)
                chosen += best
            }
            return chosen.toIntArray()
        }

        override fun close() {
            closed++
        }
    }

    private companion object {
        const val ITERATIONS = 5

        fun unit(v: FloatArray): FloatArray {
            val norm = sqrt(v.sumOf { (it * it).toDouble() }).toFloat()
            return if (norm > 0f) FloatArray(v.size) { v[it] / norm } else v.copyOf()
        }

        fun dot(a: FloatArray, b: FloatArray): Float = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
    }
}

class FakeTrackFeaturesStore(private val library: FakeLibraryRepository = FakeLibraryRepository()) : TrackFeaturesStore {
    val features = MutableStateFlow<Map<TrackId, TrackFeatures>>(emptyMap())
    val failures = mutableMapOf<TrackId, Boolean>()

    override suspend fun all() = features.value.values.toList()
    override suspend fun get(id: TrackId) = features.value[id]
    override suspend fun put(features: TrackFeatures) {
        this.features.value += features.trackId to features
        attempts.remove(features.trackId)
    }

    /** Intentos anotados antes de analizar y todavía sin resultado bueno. */
    val attempts = mutableMapOf<TrackId, Int>()

    override suspend fun markAttempt(id: TrackId, version: Int) {
        attempts[id] = (attempts[id] ?: 0) + 1
    }

    override suspend fun pending(version: Int, maxAttempts: Int, limit: Int): List<Track> =
        library.tracks.value.filter { it.id !in features.value && it.id !in failures }.take(limit)

    /** Pistas en línea que "ya sonaron" para las pruebas. */
    val playedOnline = mutableListOf<Track>()

    override suspend fun pendingPlayedOnline(version: Int, maxAttempts: Int, limit: Int): List<Track> =
        playedOnline.filter { it.id !in features.value && it.id !in failures }.take(limit)

    override suspend fun markFailed(id: TrackId, version: Int, permanent: Boolean) {
        failures[id] = permanent
    }

    override suspend fun clearFailures() = failures.clear()

    override fun observeProgress(version: Int, maxAttempts: Int): Flow<AnalysisProgress> =
        combine(features, library.tracks) { f, tracks -> AnalysisProgress(f.size, tracks.size, failures.size) }
}

class FakeSignalStore : SignalStore {
    val events = MutableStateFlow<List<PlayEvent>>(emptyList())
    val feedback = mutableMapOf<TrackId, Pair<Feedback, Long>>()
    val playlistAdds = mutableMapOf<TrackId, Long>()
    val downloads = mutableMapOf<TrackId, Long>()

    override suspend fun playEvents(sinceMs: Long) = events.value.filter { it.startedAtMs >= sinceMs }
    override suspend fun feedback() = feedback.toMap()
    override suspend fun playlistAdds() = playlistAdds.toMap()
    override suspend fun downloads() = downloads.toMap()
    override fun observePlayEventCount(): Flow<Int> = events.map { it.size }
    override suspend fun clearHistory() {
        events.value = emptyList()
    }
}

class FakeTasteStore : TasteStore {
    val clusters = MutableStateFlow<List<TasteCluster>>(emptyList())
    val seeds = MutableStateFlow<List<TasteSeed>>(emptyList())
    val arms = mutableMapOf<String, Pair<Float, Float>>()
    val served = mutableMapOf<TrackId, ServedRecommendation>()

    override suspend fun clusters() = clusters.value
    override suspend fun replaceClusters(clusters: List<TasteCluster>) {
        this.clusters.value = clusters
    }
    override fun observeClusters(): Flow<List<TasteCluster>> = clusters
    override fun observeSeeds(): Flow<List<TasteSeed>> = seeds
    override suspend fun seeds() = seeds.value
    override suspend fun setSeeds(seeds: List<TasteSeed>) {
        this.seeds.value = seeds
    }
    override suspend fun banditArms() = arms.toMap()
    override suspend fun updateArm(arm: String, success: Boolean) {
        val (a, b) = arms[arm] ?: (1f to 1f)
        arms[arm] = if (success) (a + 1f) to b else a to (b + 1f)
    }
    override suspend fun recordServed(served: List<ServedRecommendation>) {
        served.forEach { this.served[it.trackId] = it }
    }
    override suspend fun served(id: TrackId) = served[id]
    override suspend fun servedSince(sinceMs: Long) = served.values.filter { it.servedAtMs >= sinceMs }.sortedByDescending { it.servedAtMs }
    override suspend fun clearAll() {
        clusters.value = emptyList()
        seeds.value = emptyList()
        arms.clear()
        served.clear()
    }
}

class FakeAudioAnalyzer(override val version: Int = 1) : AudioAnalyzer {
    val results = mutableMapOf<TrackId, AnalysisResult>()
    val analyzed = mutableListOf<TrackId>()

    override suspend fun analyze(track: Track): AnalysisResult {
        analyzed += track.id
        return results[track.id] ?: AnalysisResult.Failed("sin datos", permanent = true)
    }
}

class FakeRecommender : Recommender {
    val home = MutableStateFlow(HomeRecommendations())
    val summary = MutableStateFlow(TasteSummary(0, 0, 0, emptyList(), emptyList(), emptyList(), AnalysisProgress(0, 0, 0)))
    val calls = mutableListOf<String>()

    /** Lo que devuelve [explain] para cada canción. */
    val reasons = mutableMapOf<TrackId, RecommendationReason>()
    var radioResult: (Track) -> Mix = { Mix("radio-${it.id.value}", MixKind.RADIO, it.title, emptyList()) }

    /** Lo que devuelve [languageStations] (null = sin IA o modelo sin idiomas). */
    var languages: List<String>? = null

    override suspend fun languageStations(): List<String>? = languages

    override fun observeHome(): Flow<HomeRecommendations> = home
    override suspend fun refresh() {
        calls += "refresh"
    }
    override suspend fun radio(seed: Track): Mix = radioResult(seed).also { calls += "radio(${seed.id.value})" }
    override suspend fun mood(mood: Mood): Mix = Mix("mood-${mood.name}", MixKind.MOOD, mood.name, emptyList()).also {
        calls +=
            "mood($mood)"
    }
    override suspend fun onPlayed(event: PlayEvent) {
        calls += "played(${event.trackId.value})"
    }
    override suspend fun explain(id: TrackId): RecommendationReason? = reasons[id]
    override suspend fun saveSeeds(seeds: List<TasteSeed>) {
        calls += "seeds(${seeds.size})"
    }
    override fun observeSummary(): Flow<TasteSummary> = summary

    /** Mientras no se complete, olvidar espera (rehacer las recomendaciones tarda). */
    var slow: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    override suspend fun forgetMe() {
        slow?.await()
        calls += "forget"
    }
}

class FakeSimilarArtists(val similar: MutableMap<String, List<String>> = mutableMapOf()) : SimilarArtistsSource {
    override suspend fun similarTo(artist: String, limit: Int): List<String> = similar[artist].orEmpty().take(limit)
}

/** Géneros por artista en memoria; null = se preguntó y nadie lo sabía. */
class FakeArtistGenreStore(val genres: MutableMap<String, String?> = mutableMapOf()) : ArtistGenreStore {
    override suspend fun all(): Map<String, String> = genres.mapNotNull { (artist, genre) -> genre?.let { artist to it } }.toMap()

    override suspend fun asked(artist: String): Boolean = artistGenreKey(artist) in genres

    override suspend fun remember(artist: String, genre: String?) {
        val key = artistGenreKey(artist)
        if (genre == null && genres[key] != null) return
        genres[key] = genre
    }
}

/** Lo que "sabe" iTunes de cada artista (por nombre tal cual); anota a quién se preguntó. */
class FakeArtistGenreSource(val known: Map<String, String> = emptyMap()) : ArtistGenreSource {
    val asked = mutableListOf<String>()
    var failure: Exception? = null

    override suspend fun genreOf(artist: String): String? {
        asked += artist
        failure?.let { throw it }
        return known[artist]
    }
}

/** "A continuación" por título de la canción semilla. */
class FakeRelatedTracks(val related: MutableMap<String, List<RemoteTrack>> = mutableMapOf()) : RelatedTracksSource {
    val asked = mutableListOf<String>()

    override suspend fun relatedTo(track: Track, limit: Int): List<RemoteTrack> {
        asked += track.title
        return related[track.title].orEmpty().take(limit)
    }
}

class FakeDeviceIntegrity(
    override var report: IntegrityReport =
        IntegrityReport(SignatureState.NOT_CONFIGURED, rooted = false, hooked = false, certSha256 = "ab12"),
) : DeviceIntegrity

/** Modelos de IA para pruebas: solo el estado (elegir el algoritmo lo cambia); no baja nada. */
class FakeIaModels(initial: IaModelsState = IaModelsState()) : IaModels {
    override val state = MutableStateFlow(initial)

    override fun refresh() = Unit

    override fun choose(algorithm: RecommendationAlgorithm) {
        state.value = state.value.copy(algorithm = algorithm)
    }

    override fun download(variant: IaVariant) = Unit

    override fun cancelDownload() = Unit

    override fun setWifiOnly(wifiOnly: Boolean) = Unit

    override fun remove(variant: IaVariant) = Unit

    override fun activeDir(): File? = null
}
