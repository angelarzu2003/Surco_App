package dev.angel.sonora.feature.home

import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickAccessCellsTest {
    @Test
    fun `only full rows of three are shown, up to nine`() {
        assertEquals(9, visibleCells((1..14).toList()).size)
        assertEquals(6, visibleCells((1..7).toList()).size)
        assertEquals(3, visibleCells((1..5).toList()).size)
    }

    @Test
    fun `fewer than a row are all shown`() {
        assertEquals(listOf(1, 2), visibleCells(listOf(1, 2)))
        assertEquals(emptyList<Int>(), visibleCells(emptyList<Int>()))
    }

    @Test
    fun `quick access lists discovery mixes, numbering the taste groups and skipping empty ones`() {
        fun mix(kind: MixKind, id: String, size: Int = 3) =
            Mix(id, kind, id, (1L..size.toLong()).map { Recommendation(testTrack(it), RecommendationReason.Session, 1f) })
        val recs = HomeRecommendations(
            forYou = mix(MixKind.FOR_YOU, "para-ti"),
            clusterMixes = listOf(mix(MixKind.CLUSTER, "c1"), mix(MixKind.CLUSTER, "c2")),
            similarTo = mix(MixKind.SIMILAR_TO, "parecidas"),
            discoveries = mix(MixKind.DISCOVERIES, "vacio", size = 0),
            aiDiscoveries = mix(MixKind.AI_DISCOVERIES, "ia"),
        )

        val lists = discoveryLists(recs)

        assertEquals(listOf("para-ti", "ia", "parecidas", "c1", "c2"), lists.map { it.mix.id })
        assertEquals(listOf(0, 1), lists.filter { it.mix.kind == MixKind.CLUSTER }.map { it.clusterIndex })
    }
}
