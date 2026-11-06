package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class GradualMixTest {

    private fun mix(ids: LongRange) =
        Mix("for_you", MixKind.FOR_YOU, "", ids.map { Recommendation(testTrack(it), RecommendationReason.Session, 1f) })

    private fun Mix.ids() = items.map { it.track.id.value }

    @Test
    fun `even when the taste moved only two songs change, from the bottom, and the rest stay in place`() {
        val result = GradualMix.blend(mix(1L..10L), mix(11L..20L), usable = { true })!!
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 11L, 12L), result.ids())
    }

    @Test
    fun `what you already heard is what goes first, in its own place`() {
        val heard = setOf(2L, 5L, 7L)
        val result = GradualMix.blend(mix(1L..10L), mix(3L..12L), usable = { true }, heard = { it.track.id.value in heard })!!
        // 7 y 5 salen (las de más abajo de las escuchadas); 2 se queda para la próxima.
        assertEquals(listOf(1L, 2L, 3L, 4L, 11L, 6L, 12L, 8L, 9L, 10L), result.ids())
    }

    @Test
    fun `when nothing moved nothing changes`() {
        val result = GradualMix.blend(mix(1L..10L), mix(1L..10L).let { it.copy(items = it.items.reversed()) }, usable = { true })!!
        assertEquals((1L..10L).toList(), result.ids())
    }

    @Test
    fun `a disliked song always leaves, even past the limit`() {
        val bad = setOf(1L, 2L, 3L)
        val result = GradualMix.blend(mix(1L..10L), mix(11L..20L), usable = { it.track.id.value !in bad })!!
        assertEquals(listOf(11L, 12L, 13L, 4L, 5L, 6L, 7L, 8L, 14L, 15L), result.ids())
    }

    @Test
    fun `a song in both lists is not repeated`() {
        val result = GradualMix.blend(mix(1L..10L), mix(5L..14L), usable = { true })!!
        assertEquals(result.ids().distinct(), result.ids())
        assertEquals(10, result.items.size)
    }

    @Test
    fun `without previous picks the new ones are shown as they are`() {
        val fresh = mix(1L..10L)
        assertSame(fresh, GradualMix.blend(null, fresh, usable = { true }))
    }
}
