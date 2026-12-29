package dev.angel.sonora.core.data.recommendation

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackFeatures
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.ServedRecommendation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecommenderStoresTest : DatabaseTest() {

    private val features by lazy { RoomTrackFeaturesStore(db.recommenderDao(), Dispatchers.IO) }
    private val remote by lazy { RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO) }

    private fun features(id: TrackId, version: Int = 2) = TrackFeatures(
        trackId = id, bpm = 120f, beatStrength = 0.5f, key = 9, major = false, keyConfidence = 0.7f, energy = 0.6f,
        loudnessLufs = -9.5f, brightness = 0.4f, spectralCutoffHz = 16_000f, suspectedLossy = true, suspectedUpsampled = false,
        embedding = floatArrayOf(0.5f, -1.25f, 3.0f, 0f), version = version, analyzedAtMs = 7,
    )

    @Test
    fun `progress counts only songs on the phone and played online songs are pending a sample`() = runTest {
        sync.replace(listOf(entity("1"), entity("2")))
        val local = library.observeTracks(TrackFilter.All).first()
        val online = remote.upsert(listOf(RemoteTrack(TrackSource.AUDIUS, "a1", "En línea", "X", durationMs = 200_000))).single()

        // Sin escucharla, la canción en línea no se analiza.
        assertTrue(features.pendingPlayedOnline(2, 2, 10).isEmpty())
        history.record(PlayEvent(online.id, 1_000, 60_000, 200_000, PlayEndReason.SKIPPED, PlayOrigin.MANUAL, AudioOutput.SPEAKER))
        assertEquals(listOf(online.id), features.pendingPlayedOnline(2, 2, 10).map { it.id })

        features.put(features(local[0].id))
        features.put(features(online.id))
        val progress = features.observeProgress(2, 2).first()
        // Antes daba "2 de 2"... o "3 de 2" con la canción en línea analizada.
        assertEquals(1, progress.analyzed)
        assertEquals(2, progress.total)
        assertTrue(features.pendingPlayedOnline(2, 2, 10).isEmpty())
        assertEquals(listOf(local[1].id), features.pending(2, 2, 10).map { it.id })
    }

    @Test
    fun `features survive the float16 round trip and an older version counts as pending`() = runTest {
        sync.replace(listOf(entity("1")))
        val id = library.observeTracks(TrackFilter.All).first().single().id
        features.put(features(id, version = 1))

        val stored = features.get(id)!!
        assertArrayEquals(floatArrayOf(0.5f, -1.25f, 3.0f, 0f), stored.embedding, 1e-3f)
        assertEquals(-9.5f, stored.loudnessLufs!!, 1e-6f)
        assertEquals(listOf(id), features.pending(2, 2, 10).map { it.id })
    }

    @Test
    fun `permanent failures stop retries until cleared`() = runTest {
        sync.replace(listOf(entity("1")))
        val id = library.observeTracks(TrackFilter.All).first().single().id
        features.markFailed(id, 2, permanent = true)
        assertTrue(features.pending(2, 2, 10).isEmpty())
        assertEquals(1, features.observeProgress(2, 2).first().failed)

        features.clearFailures()
        assertEquals(listOf(id), features.pending(2, 2, 10).map { it.id })
    }

    @Test
    fun `an analysis that never reported back stops being retried and a later success clears it`() = runTest {
        sync.replace(listOf(entity("1")))
        val id = library.observeTracks(TrackFilter.All).first().single().id

        // Dos intentos sin resultado: el motor nativo cerró la app a mitad las dos veces.
        features.markAttempt(id, 2)
        assertEquals(listOf(id), features.pending(2, 2, 10).map { it.id })
        features.markAttempt(id, 2)
        assertTrue(features.pending(2, 2, 10).isEmpty())
        assertEquals(1, features.observeProgress(2, 2).first().failed)

        // Si al final sale bien (p. ej. tras "Reintentar"), deja de contar como fallida.
        features.put(features(id))
        assertEquals(0, features.observeProgress(2, 2).first().failed)
    }

    @Test
    fun `a song deleted meanwhile does not take the rest of the mix down with it`() = runTest {
        val taste = RoomTasteStore(db.recommenderDao(), Dispatchers.IO)
        sync.replace(listOf(entity("1"), entity("2")))
        val (kept, deleted) = library.observeTracks(TrackFilter.All).first().map { it.id }
        sync.replace(listOf(entity("1")))

        taste.recordServed(listOf(kept, deleted).map { ServedRecommendation(it, "b", RecommendationReason.Popular, servedAtMs = 7) })

        assertEquals(listOf(kept), taste.servedSince(0).map { it.trackId })
    }

    @Test
    fun `every recommendation reason survives being stored`() {
        val reasons = listOf(
            RecommendationReason.TasteCluster("Faros, Ruta"),
            RecommendationReason.SimilarTo("Marea alta", "Faros"),
            RecommendationReason.Session,
            RecommendationReason.TimeOfDay,
            RecommendationReason.Artist("Faros"),
            RecommendationReason.RelatedArtist("Soda Stereo", "Faros"),
            RecommendationReason.Discovery("LOFI"),
            RecommendationReason.Discovery(null),
            RecommendationReason.Seed("Rock"),
            RecommendationReason.Popular,
        )
        reasons.forEach { assertEquals(it, ReasonCodec.decode(ReasonCodec.encode(it))) }
    }
}
