package dev.angel.sonora.feature.search

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class SongResultTest {

    private fun online(id: String, title: String, artist: String = "Tame Impala", durationMs: Long = 216_000) =
        RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = durationMs)

    @Test
    fun `the song you already have takes the place of the online one`() {
        val mine = testTrack(1, title = "the less i know the better", artist = "TAME IMPALA", durationMs = 218_000)
        val found = listOf(online("a", "Let It Happen"), online("b", "The Less I Know The Better"))
        assertEquals(listOf(SongResult.Online(found[0]), SongResult.Mine(mine)), preferMine(found, listOf(mine)))
        val unknown = found[1].copy(durationMs = 0)
        assertEquals("sin saber cuánto dura", SongResult.Mine(mine), preferMine(listOf(unknown), listOf(mine)).single())
        assertEquals("sin lo del teléfono", found.map(SongResult::Online), preferMine(found, emptyList()))
    }

    @Test
    fun `another version or another artist is another song`() {
        val live = testTrack(1, title = "The Less I Know The Better", artist = "Tame Impala", durationMs = 280_000)
        val cover = testTrack(2, title = "The Less I Know The Better", artist = "Andy Crisis", durationMs = 216_000)
        val found = online("b", "The Less I Know The Better")
        assertEquals(SongResult.Online(found), preferMine(listOf(found), listOf(live, cover)).single())
        // De dos archivos con el mismo nombre, el que dura lo mismo.
        val studio = testTrack(3, title = "The Less I Know The Better", artist = "Tame Impala", durationMs = 217_000)
        assertEquals(SongResult.Mine(studio), preferMine(listOf(found), listOf(live, studio)).single())
    }
}
