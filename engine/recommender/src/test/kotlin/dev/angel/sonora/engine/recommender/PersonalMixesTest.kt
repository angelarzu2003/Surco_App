package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalMixesTest {
    private val config = RecommenderConfig()

    private fun mix(id: String, vararg tracks: Long) =
        Mix(id, MixKind.CLUSTER, id, tracks.map { Recommendation(testTrack(it), RecommendationReason.Popular, 1f) })

    @Test
    fun `favorites and new songs take turns`() {
        assertEquals(listOf(1, 10, 2, 20, 3), PersonalMixes.alternate(listOf(1, 2, 3), listOf(10, 20)))
    }

    @Test
    fun `the supermix takes one from each mix in turn without repeating`() {
        val a = mix("a", 1, 2, 3)
        val b = mix("b", 4, 2, 5)
        val supermix = PersonalMixes.supermix(listOf(a, b), config)!!
        assertEquals(MixKind.SUPERMIX, supermix.kind)
        assertEquals(listOf(1L, 4L, 2L, 3L, 5L), supermix.items.map { it.track.id.value })
    }

    @Test
    fun `a single mix is not a supermix`() {
        assertNull(PersonalMixes.supermix(listOf(mix("a", 1, 2, 3, 4, 5, 6)), config))
    }

    private fun event(id: Long, listenedMs: Long, end: PlayEndReason) =
        PlayEvent(TrackId(id), 0L, listenedMs, 200_000, end, PlayOrigin.MANUAL, AudioOutput.SPEAKER)

    @Test
    fun `a song skipped at the start twice, and never heard to the end, stops being recommended`() {
        val events = listOf(
            event(1, 5_000, PlayEndReason.SKIPPED),
            event(1, 3_000, PlayEndReason.SKIPPED),
            event(2, 5_000, PlayEndReason.SKIPPED),
            event(2, 4_000, PlayEndReason.SKIPPED),
            event(2, 200_000, PlayEndReason.COMPLETED),
            event(3, 5_000, PlayEndReason.SKIPPED),
        )
        val skipped = Signals.skippedOften(events)
        assertTrue(TrackId(1) in skipped)
        assertEquals(setOf(TrackId(1)), skipped)
    }
}
