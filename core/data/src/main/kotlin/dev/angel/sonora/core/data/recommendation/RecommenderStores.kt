package dev.angel.sonora.core.data.recommendation

import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.dao.RecommenderDao
import dev.angel.sonora.core.database.entity.AnalysisFailureEntity
import dev.angel.sonora.core.database.entity.BanditArmEntity
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.database.entity.ServedRecommendationEntity
import dev.angel.sonora.core.database.entity.TasteClusterEntity
import dev.angel.sonora.core.database.entity.TasteSeedEntity
import dev.angel.sonora.core.database.entity.TrackFeaturesEntity
import dev.angel.sonora.core.domain.model.AnalysisProgress
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TasteCluster
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.ServedRecommendation
import dev.angel.sonora.core.domain.recommendation.SignalStore
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.recommendation.TrackFeaturesStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
class RoomTrackFeaturesStore @Inject constructor(private val dao: RecommenderDao, @IoDispatcher private val io: CoroutineDispatcher) :
    TrackFeaturesStore {

    /**
     * Lo analizado, en memoria: el recomendador lo lee completo en cada actualización de Inicio (cientos o miles de
     * vectores) y solo cambia con [put]. Las filas que se borran en cascada al quitar canciones quedan aquí, pero quien
     * lo usa ya se queda solo con las canciones que existen.
     */
    private var cached: List<TrackFeatures>? = null
    private val cacheLock = Mutex()

    override suspend fun all(): List<TrackFeatures> = cacheLock.withLock {
        cached ?: withContext(io) { dao.allFeatures().map { it.toDomain() } }.also { cached = it }
    }

    override suspend fun get(id: TrackId): TrackFeatures? = withContext(io) { dao.features(id.value)?.toDomain() }

    override suspend fun put(features: TrackFeatures) = cacheLock.withLock {
        withContext(io) {
            dao.saveFeatures(features.toEntity())
            // El intento anotado antes de analizar ya no cuenta: si no, "fallidas" la sumaría.
            dao.deleteFailure(features.trackId.value)
        }
        cached = cached?.let { list -> list.filterNot { it.trackId == features.trackId } + features }
    }

    override suspend fun pending(version: Int, maxAttempts: Int, limit: Int): List<Track> = withContext(io) {
        dao.pending(version, maxAttempts, limit).map { it.toDomain() }
    }

    override suspend fun pendingPlayedOnline(version: Int, maxAttempts: Int, limit: Int): List<Track> = withContext(io) {
        dao.pendingPlayedOnline(version, maxAttempts, limit).map { it.toDomain() }
    }

    override suspend fun markFailed(id: TrackId, version: Int, permanent: Boolean) = withContext(io) {
        val previous = dao.failure(id.value)?.takeIf { it.version == version }
        val attempts = if (permanent) PERMANENT_ATTEMPTS else (previous?.attempts ?: 0) + 1
        dao.upsertFailure(AnalysisFailureEntity(id.value, version, attempts, System.currentTimeMillis()))
    }

    override suspend fun markAttempt(id: TrackId, version: Int) = markFailed(id, version, permanent = false)

    private companion object {
        /** Más que cualquier límite de reintentos razonable. */
        const val PERMANENT_ATTEMPTS = 1_000
    }

    override suspend fun clearFailures() = withContext(io) { dao.clearFailures() }

    override fun observeProgress(version: Int, maxAttempts: Int): Flow<AnalysisProgress> = combine(
        dao.observeAnalyzedCount(version),
        dao.observeLibraryCount(),
        dao.observeFailedCount(version, maxAttempts),
    ) { analyzed, total, failed -> AnalysisProgress(analyzed, total, failed) }
}

@Singleton
class RoomSignalStore @Inject constructor(private val dao: RecommenderDao, @IoDispatcher private val io: CoroutineDispatcher) :
    SignalStore {

    override suspend fun playEvents(sinceMs: Long): List<PlayEvent> = withContext(io) { dao.playEventsSince(sinceMs).map { it.toDomain() } }

    override suspend fun feedback(): Map<TrackId, Pair<Feedback, Long>> = withContext(io) {
        dao.feedback().mapNotNull { row ->
            Feedback.entries.firstOrNull { it.name == row.type }?.let { TrackId(row.trackId) to (it to row.at) }
        }.toMap()
    }

    override suspend fun playlistAdds(): Map<TrackId, Long> = withContext(io) {
        dao.playlistAdds().associate { TrackId(it.trackId) to it.at }
    }

    override suspend fun downloads(): Map<TrackId, Long> = withContext(io) { dao.downloads().associate { TrackId(it.trackId) to it.at } }

    override fun observePlayEventCount(): Flow<Int> = dao.observePlayEventCount()

    override suspend fun clearHistory() = withContext(io) { dao.deletePlayEvents() }
}

@Singleton
class RoomTasteStore @Inject constructor(private val dao: RecommenderDao, @IoDispatcher private val io: CoroutineDispatcher) : TasteStore {

    override suspend fun clusters(): List<TasteCluster> = withContext(io) { dao.clusters().map { it.toDomain() } }

    override suspend fun replaceClusters(clusters: List<TasteCluster>) = withContext(io) {
        dao.replaceClusters(
            clusters.map {
                TasteClusterEntity(it.id, VectorCodec.encode(it.centroid), it.weight, it.label, it.updatedAtMs)
            },
        )
    }

    override fun observeClusters(): Flow<List<TasteCluster>> = dao.observeClusters().map { list -> list.map { it.toDomain() } }

    override fun observeSeeds(): Flow<List<TasteSeed>> = dao.observeSeeds().map { list -> list.mapNotNull { it.toDomain() } }

    override suspend fun seeds(): List<TasteSeed> = withContext(io) { dao.seeds().mapNotNull { it.toDomain() } }

    override suspend fun setSeeds(seeds: List<TasteSeed>) = withContext(io) {
        dao.replaceSeeds(seeds.map { TasteSeedEntity(kind = it.kind.name, value = it.value) })
    }

    override suspend fun banditArms(): Map<String, Pair<Float, Float>> = withContext(io) {
        dao.arms().associate { it.arm to (it.alpha to it.beta) }
    }

    override suspend fun updateArm(arm: String, success: Boolean) = withContext(io) {
        val current = dao.arm(arm) ?: BanditArmEntity(arm, 1f, 1f)
        dao.upsertArm(if (success) current.copy(alpha = current.alpha + 1f) else current.copy(beta = current.beta + 1f))
    }

    override suspend fun recordServed(served: List<ServedRecommendation>) = withContext(io) {
        dao.upsertServed(served.map { ServedRecommendationEntity(it.trackId.value, it.arm, ReasonCodec.encode(it.reason), it.servedAtMs) })
    }

    override suspend fun served(id: TrackId): ServedRecommendation? = withContext(io) {
        dao.served(id.value)?.toDomain()
    }

    override suspend fun servedSince(sinceMs: Long): List<ServedRecommendation> = withContext(io) {
        dao.servedSince(sinceMs).map { it.toDomain() }
    }

    override suspend fun clearAll() = withContext(io) { dao.clearProfile() }
}

/** Motivos como texto corto: "cluster:Lo-fi", "similar:Título|Artista", "artist:Nombre"… */
internal object ReasonCodec {
    private const val SEPARATOR = '|'

    fun encode(reason: RecommendationReason): String = when (reason) {
        is RecommendationReason.TasteCluster -> "cluster:${reason.label}"
        is RecommendationReason.SimilarTo -> "similar:${reason.title}$SEPARATOR${reason.artist}"
        RecommendationReason.Session -> "session"
        RecommendationReason.TimeOfDay -> "time"
        is RecommendationReason.Artist -> "artist:${reason.name}"
        is RecommendationReason.RelatedArtist -> "related:${reason.name}$SEPARATOR${reason.relatedTo}"
        is RecommendationReason.Discovery -> "discovery:${reason.genre.orEmpty()}"
        is RecommendationReason.Seed -> "seed:${reason.value}"
        RecommendationReason.Popular -> "popular"
        RecommendationReason.AiDiscovery -> "ai"
    }

    fun decode(text: String): RecommendationReason {
        val kind = text.substringBefore(':')
        val value = text.substringAfter(':', "")
        return when (kind) {
            "cluster" -> RecommendationReason.TasteCluster(value)
            "similar" -> RecommendationReason.SimilarTo(value.substringBefore(SEPARATOR), value.substringAfter(SEPARATOR, ""))
            "session" -> RecommendationReason.Session
            "time" -> RecommendationReason.TimeOfDay
            "artist" -> RecommendationReason.Artist(value)
            "related" -> RecommendationReason.RelatedArtist(value.substringBefore(SEPARATOR), value.substringAfter(SEPARATOR, ""))
            "discovery" -> RecommendationReason.Discovery(value.ifBlank { null })
            "seed" -> RecommendationReason.Seed(value)
            "ai" -> RecommendationReason.AiDiscovery
            else -> RecommendationReason.Popular
        }
    }
}

private fun TrackFeaturesEntity.toDomain() = TrackFeatures(
    trackId = TrackId(trackId),
    bpm = bpm,
    beatStrength = beatStrength,
    key = musicalKey,
    major = major,
    keyConfidence = keyConfidence,
    energy = energy,
    loudnessLufs = loudnessLufs,
    brightness = brightness,
    spectralCutoffHz = spectralCutoffHz,
    suspectedLossy = suspectedLossy,
    suspectedUpsampled = suspectedUpsampled,
    embedding = VectorCodec.decode(embedding),
    version = version,
    analyzedAtMs = analyzedAt,
    mixInMs = mixInMs,
    mixOutMs = mixOutMs,
    mixFadeMs = mixFadeMs,
)

private fun TrackFeatures.toEntity() = TrackFeaturesEntity(
    trackId = trackId.value,
    bpm = bpm,
    beatStrength = beatStrength,
    musicalKey = key,
    major = major,
    keyConfidence = keyConfidence,
    energy = energy,
    loudnessLufs = loudnessLufs?.takeIf { it.isFinite() },
    brightness = brightness,
    spectralCutoffHz = spectralCutoffHz,
    suspectedLossy = suspectedLossy,
    suspectedUpsampled = suspectedUpsampled,
    embedding = VectorCodec.encode(embedding),
    version = version,
    analyzedAt = analyzedAtMs,
    mixInMs = mixInMs,
    mixOutMs = mixOutMs,
    mixFadeMs = mixFadeMs,
)

private fun ServedRecommendationEntity.toDomain() = ServedRecommendation(TrackId(trackId), arm, ReasonCodec.decode(reason), servedAt)

private fun TasteClusterEntity.toDomain() = TasteCluster(id, VectorCodec.decode(centroid), weight, label, updatedAt)

private fun TasteSeedEntity.toDomain(): TasteSeed? = TasteSeed.Kind.entries.firstOrNull { it.name == kind }?.let { TasteSeed(it, value) }

/** La duración no se guarda: se recupera de lo escuchado y la fracción. */
private fun PlayEventEntity.toDomain() = PlayEvent(
    trackId = TrackId(trackId),
    startedAtMs = startedAt,
    listenedMs = listenedMs,
    durationMs = if (fraction > 0f) (listenedMs / fraction).toLong() else 0L,
    endReason = PlayEndReason.entries.firstOrNull { it.name == endReason } ?: PlayEndReason.STOPPED,
    origin = PlayOrigin.entries.firstOrNull { it.name == origin } ?: PlayOrigin.MANUAL,
    output = AudioOutput.entries.firstOrNull { it.name == output } ?: AudioOutput.UNKNOWN,
)
