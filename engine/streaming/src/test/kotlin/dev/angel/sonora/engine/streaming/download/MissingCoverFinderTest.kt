package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.testing.FakeRemoteTrackRepository
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MissingCoverFinderTest {

    private val tracks = FakeRemoteTrackRepository()
    private var asked = 0
    private var answer: () -> SongMatch? = { SongMatch("Always", "Panic! at the Disco", "Vices & Virtues", COVER) }

    private val finder = MissingCoverFinder(
        search = {
            object : ArtworkSearch {
                override suspend fun identify(query: SongQuery): SongMatch? {
                    asked++
                    return answer()
                }

                override suspend fun download(url: String): ByteArray = error("solo se guarda la dirección")
                override suspend fun candidates(text: String, limit: Int): List<SongMatch> = emptyList()
            }
        },
        tracks = tracks,
    )

    private suspend fun song() =
        tracks.upsert(listOf(RemoteTrack(TrackSource.AUDIUS, "1", "Always", "Panic! At The Disco", durationMs = 0))).single()
            .copy(artworkUri = null)

    @Test
    fun `a download without a cover gets the one of its song`() = runTest {
        val song = song()
        finder.find(listOf(song))
        assertEquals(COVER, tracks.artwork[song.id])
    }

    @Test
    fun `the cover of another artist is not used and it is asked only once`() = runTest {
        answer = { SongMatch("Always", "Bon Jovi", "Cross Road", COVER) }
        val song = song()
        finder.find(listOf(song))
        finder.find(listOf(song))
        assertNull(tracks.artwork[song.id])
        assertEquals(1, asked)
    }

    @Test
    fun `without an answer it is asked again later`() = runTest {
        val song = song()
        val found = answer
        answer = { throw IOException("sin red") }
        finder.find(listOf(song))
        answer = found
        finder.find(listOf(song))
        assertEquals(COVER, tracks.artwork[song.id])
    }

    private companion object {
        const val COVER = "https://cdn.example/portada.jpg"
    }
}
