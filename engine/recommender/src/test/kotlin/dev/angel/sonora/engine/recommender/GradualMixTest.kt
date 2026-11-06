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
    fun `a few new plays change only part of quick picks`() {
        // Todo lo calculado ahora es distinto (p. ej. tras 3 canciones de otro género): entran 3 de 10, no las 10.
        val result = GradualMix.blend(mix(1L..10L), mix(11L..20L)) { true }!!
        assertEquals(10, result.items.size)
        assertEquals((1L..7L).toList(), result.ids().filter { it <= 10 })
        assertEquals(listOf(11L, 12L, 13L), result.ids().filter { it > 10 })
    }

    @Test
    fun `what you already heard makes room for new picks`() {
        val heard = setOf(1L, 2L, 3L, 4L, 5L)
        val result = GradualMix.blend(mix(1L..10L), mix(11L..20L)) { it.track.id.value !in heard }!!
        assertEquals((6L..10L).toList(), result.ids().filter { it <= 10 })
        assertEquals(5, result.ids().count { it > 10 })
    }

    @Test
    fun `a song in both lists is not repeated`() {
        val result = GradualMix.blend(mix(1L..10L), mix(5L..14L)) { true }!!
        assertEquals(result.ids().distinct(), result.ids())
        assertEquals(10, result.items.size)
    }

    @Test
    fun `without previous picks the new ones are shown as they are`() {
        val fresh = mix(1L..10L)
        assertSame(fresh, GradualMix.blend(null, fresh) { true })
    }
}
