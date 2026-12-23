package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherPlanTest {

    @Test
    fun `a refused YouTube address is asked to the next plan`() {
        assertTrue(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.NEWPIPE, emptySet()))
        assertTrue(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.YTDLP, setOf(ProviderId.NEWPIPE)))
    }

    @Test
    fun `it never asks the same plan twice`() {
        assertFalse(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.NEWPIPE, setOf(ProviderId.NEWPIPE)))
    }

    @Test
    fun `a lossless format is never swapped for another one`() {
        assertFalse(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.NEWPIPE, emptySet(), "audio/flac"))
        assertTrue(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.NEWPIPE, emptySet(), "audio/mp4"))
    }

    @Test
    fun `a chosen format the first plan does not have is looked for in the others`() {
        val aac = listOf(StreamCandidate(ProviderId.INNERTUBE, "https://a", "audio/mp4"))

        assertEquals(setOf(ProviderId.INNERTUBE), OtherPlan.lackingFormat(TrackSource.YOUTUBE, aac, "audio/webm"))
        assertEquals(emptySet<ProviderId>(), OtherPlan.lackingFormat(TrackSource.YOUTUBE, aac, "audio/mp4"))
        assertEquals(emptySet<ProviderId>(), OtherPlan.lackingFormat(TrackSource.JAMENDO, aac, "audio/webm"))
    }

    @Test
    fun `other sources fail right away`() {
        assertFalse(OtherPlan.worthAsking(TrackSource.JAMENDO, ProviderId.JAMENDO, emptySet()))
        assertFalse(OtherPlan.worthAsking(TrackSource.YOUTUBE, ProviderId.FALLBACK, emptySet()))
    }
}
