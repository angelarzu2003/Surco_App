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
    fun `the first list is big and the rest go two by two, up to nine`() {
        assertEquals(Mosaic(1, listOf(listOf(2, 3), listOf(4, 5), listOf(6, 7), listOf(8, 9))), mosaicOf((1..14).toList()))
        assertEquals(Mosaic(1, listOf(listOf(2, 3), listOf(4))), mosaicOf((1..4).toList()))
    }

    @Test
    fun `a single list is shown alone and without lists there is no section`() {
        assertEquals(Mosaic(1, emptyList()), mosaicOf(listOf(1)))
        assertEquals(null, mosaicOf(emptyList<Int>()))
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
