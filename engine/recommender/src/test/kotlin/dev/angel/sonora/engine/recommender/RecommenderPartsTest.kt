package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.CamelotKey
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.testFeatures
import dev.angel.sonora.core.testing.testTrack
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalsTest {
    private val day = 1.days.inWholeMilliseconds
    private val now = 100 * day

    private fun event(id: Long, at: Long, listened: Long, duration: Long = 200_000, reason: PlayEndReason = PlayEndReason.COMPLETED) =
        PlayEvent(TrackId(id), at, listened, duration, reason, PlayOrigin.MANUAL, AudioOutput.SPEAKER)

    @Test
    fun `each event type gets the weight from the plan`() {
        assertEquals(Signals.COMPLETE, Signals.eventWeight(event(1, 0, 190_000)))
        assertEquals(Signals.PARTIAL, Signals.eventWeight(event(1, 0, 120_000, reason = PlayEndReason.STOPPED)))
        assertEquals(Signals.SKIP_EARLY, Signals.eventWeight(event(1, 0, 10_000, reason = PlayEndReason.SKIPPED)))
        assertEquals(Signals.SKIP_LATE, Signals.eventWeight(event(1, 0, 60_000, reason = PlayEndReason.SKIPPED)))
    }

    @Test
    fun `weights halve every thirty days and add likes, playlists and downloads`() {
        val halfLife = 30.days
        assertEquals(0.5f, Signals.decay(30 * day, halfLife), 1e-4f)

        val weights = Signals.weights(
            events = listOf(event(1, now - 30 * day, 190_000)),
            feedback = mapOf(TrackId(2) to (Feedback.LIKE to now), TrackId(3) to (Feedback.DISLIKE to now)),
            playlistAdds = mapOf(TrackId(4) to now),
            downloads = mapOf(TrackId(4) to now),
            nowMs = now,
            halfLife = halfLife,
        )
        assertEquals(0.5f, weights.getValue(TrackId(1)), 1e-4f)
        assertEquals(3f, weights.getValue(TrackId(2)), 1e-4f)
        assertEquals(-3f, weights.getValue(TrackId(3)), 1e-4f)
        assertEquals(4f, weights.getValue(TrackId(4)), 1e-4f)
    }

    @Test
    fun `a song the app put on by itself counts much less than one you chose`() {
        val chosen = event(1, 0, 200_000)
        // Empezó sola en cuanto terminó la anterior y venía de una recomendación: la puso el autoplay.
        val auto = event(2, 200_000 + 1_000, 200_000).copy(origin = PlayOrigin.RECOMMENDATION)
        // Una recomendación que tocaste (cortaste la anterior): cuenta completa.
        val skipped = event(3, 500_000, 10_000, reason = PlayEndReason.SKIPPED)
        val tapped = event(4, 510_000, 200_000).copy(origin = PlayOrigin.RECOMMENDATION)
        val weights = Signals.weights(listOf(chosen, auto, skipped, tapped), emptyMap(), emptyMap(), emptyMap(), 600_000, 30.days)
        assertEquals(Signals.COMPLETE * Signals.AUTOPLAY_SHARE, weights.getValue(TrackId(2)), 1e-3f)
        assertEquals(Signals.COMPLETE, weights.getValue(TrackId(4)), 1e-2f)
        // Saltar lo que puso el autoplay sí cuenta completo.
        val autoSkipped = event(5, 200_000 + 1_000, 5_000, reason = PlayEndReason.SKIPPED).copy(origin = PlayOrigin.RECOMMENDATION)
        val skipWeights = Signals.weights(listOf(chosen, autoSkipped), emptyMap(), emptyMap(), emptyMap(), 600_000, 30.days)
        assertEquals(Signals.SKIP_EARLY, skipWeights.getValue(TrackId(5)), 1e-2f)
    }

    @Test
    fun `playing the same song again right away counts as a repeat`() {
        val weights = Signals.weights(
            listOf(event(1, now - 10 * 60_000, 190_000), event(1, now - 5 * 60_000, 190_000)),
            emptyMap(),
            emptyMap(),
            emptyMap(),
            now,
            30.days,
        )
        assertEquals(2 * Signals.COMPLETE + Signals.REPEAT, weights.getValue(TrackId(1)), 1e-3f)
    }

    @Test
    fun `session keeps only the latest run without long pauses and drops early skips`() {
        val minute = 60_000L
        val events = listOf(
            event(1, now - 300 * minute, 190_000),
            event(2, now - 20 * minute, 190_000),
            event(3, now - 16 * minute, 10_000, reason = PlayEndReason.SKIPPED),
            event(4, now - 15 * minute, 190_000),
        )
        val session = Signals.session(events, now, 30.minutes, 10)
        assertEquals(listOf(2L, 4L), session.map { it.trackId.value })
        assertTrue(Signals.session(events, now + 120 * minute, 30.minutes, 10).isEmpty())
    }
}

class BanditTest {
    @Test
    fun `thompson sampling mostly picks the arm that is rarely skipped`() {
        val bandit = Bandit(RecommenderConfig().baseWeights, Random(7))
        val params = mapOf("base" to (2f to 20f), "session" to (30f to 2f), "discovery" to (2f to 20f), "familiar" to (2f to 20f))
        val picks = (1..200).map { bandit.choose(params) }
        assertTrue(picks.count { it == "session" } > 180)
    }

    @Test
    fun `untried arms still get explored`() {
        val bandit = Bandit(RecommenderConfig().baseWeights, Random(3))
        val picks = (1..400).map { bandit.choose(emptyMap()) }.toSet()
        assertEquals(bandit.arms.keys, picks)
    }

    @Test
    fun `beta samples average alpha over alpha plus beta`() {
        val bandit = Bandit(RecommenderConfig().baseWeights, Random(11))
        val mean = (1..4000).map { bandit.sampleBeta(3.0, 7.0) }.average()
        assertEquals(0.3, mean, 0.02)
    }
}

class OrderingTest {
    private fun rec(id: Long, artist: String, score: Float = 1f) =
        Recommendation(testTrack(id, artist = artist), RecommendationReason.Popular, score)

    @Test
    fun `no artist plays more than twice in a row when there is an alternative`() {
        val items = listOf(rec(1, "A"), rec(2, "A"), rec(3, "A"), rec(4, "A"), rec(5, "B"), rec(6, "C"))
        val ordered = Ordering.limitArtistRuns(items, 2).map { it.track.artist }
        assertEquals(listOf("A", "A", "B", "A", "A", "C"), ordered)
    }

    @Test
    fun `tempo matches within eight percent, also at double or half tempo`() {
        assertTrue(Ordering.bpmCompatible(120f, 126f, 0.08f))
        assertTrue(Ordering.bpmCompatible(120f, 61f, 0.08f))
        assertFalse(Ordering.bpmCompatible(120f, 140f, 0.08f))
        assertFalse(Ordering.bpmCompatible(0f, 120f, 0.08f))
    }

    @Test
    fun `camelot neighbours and relative keys mix, distant keys do not`() {
        val cMajor = CamelotKey.of(0, true)
        assertEquals("8B", cMajor.label)
        assertEquals("8A", CamelotKey.of(9, false).label) // La menor, relativa de Do mayor
        assertTrue(cMajor.compatibleWith(CamelotKey.of(7, true))) // Sol mayor = 9B
        assertTrue(cMajor.compatibleWith(CamelotKey.of(9, false)))
        assertFalse(cMajor.compatibleWith(CamelotKey.of(6, true))) // Fa# mayor = 2B
    }

    @Test
    fun `radio prefers the next song whose tempo and key fit`() {
        val seed = rec(1, "A")
        val clash = rec(2, "B")
        val smooth = rec(3, "C")
        val features = mapOf(
            1L to testFeatures(1, floatArrayOf(1f, 0f), bpm = 120f, key = 0),
            2L to testFeatures(2, floatArrayOf(1f, 0f), bpm = 150f, key = 6),
            3L to testFeatures(3, floatArrayOf(1f, 0f), bpm = 122f, key = 7),
        )
        val ordered = Ordering.smoothTransitions(seed, listOf(clash, smooth), features, { _, _ -> 0.5f }, 0.08f)
        assertEquals(listOf(1L, 3L, 2L), ordered.map { it.track.id.value })
    }
}

class GenresTest {
    @Test
    fun `free text genres map to explore genres`() {
        assertEquals(ExploreGenre.LOFI, Genres.classify("Lo-Fi Beats"))
        assertEquals(ExploreGenre.HIP_HOP, Genres.classify("Hip-Hop/Rap"))
        assertEquals(ExploreGenre.LATIN, Genres.classify("Reggaeton"))
        assertEquals(ExploreGenre.ROCK, Genres.classify("Indie Rock"))
        assertNull(Genres.classify(""))
        assertNull(Genres.classify("Podcast"))
        assertTrue(ExploreGenre.CHILL in Genres.neighbors(ExploreGenre.LOFI))
    }

    @Test
    fun `every mood has an online genre that audius can serve`() {
        Mood.entries.forEach { mood -> assertTrue(mood.name, Genres.forMood(mood).any { it.audiusGenre != null }) }
    }
}
