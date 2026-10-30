package dev.angel.sonora.engine.streaming.video

import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.domain.model.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Test

class SponsorBlockSegmentsTest {

    @Test
    fun `only the hash prefix of the video goes to the server`() {
        assertEquals("5f6b", SponsorBlockSegments.hashPrefix("dQw4w9WgXcQ"))
    }

    @Test
    fun `picks our video out of the prefix answer, in order, skipping unknown or broken segments`() {
        val json = """
            [
              {"videoID": "otroVideo00", "segments": [{"category": "sponsor", "actionType": "skip", "segment": [1, 2]}]},
              {"videoID": "dQw4w9WgXcQ", "hash": "5f6b…", "segments": [
                {"category": "interaction", "actionType": "skip", "segment": [200.5, 205.25], "UUID": "b"},
                {"category": "sponsor", "actionType": "skip", "segment": [10.0, 42.5], "UUID": "a", "votes": 12},
                {"category": "intro", "actionType": "skip", "segment": [0, 5]},
                {"category": "sponsor", "actionType": "mute", "segment": [60, 70]},
                {"category": "selfpromo", "actionType": "skip", "segment": [90]}
              ]}
            ]
        """.trimIndent()
        assertEquals(
            listOf(
                SkipSegment(10_000, 42_500, SkipCategory.SPONSOR),
                SkipSegment(200_500, 205_250, SkipCategory.INTERACTION),
            ),
            SponsorBlockSegments.parse(json, "dQw4w9WgXcQ"),
        )
    }
}
