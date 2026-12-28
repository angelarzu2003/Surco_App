package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.online.RoomDownloadStore
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomLibraryRepositoryTest : DatabaseTest() {

    private suspend fun listen(track: Track, fraction: Double, at: Long) = history.record(
        PlayEvent(
            trackId = track.id,
            startedAtMs = at,
            listenedMs = (track.durationMs * fraction).toLong(),
            durationMs = track.durationMs,
            endReason = PlayEndReason.COMPLETED,
            origin = PlayOrigin.MANUAL,
            output = AudioOutput.BLUETOOTH,
        ),
    )

    @Test
    fun `with many matches the best one is first, wherever its title falls in the alphabet`() = runTest {
        val others = (1..260).map { entity("$it", title = "Because of You $it", artist = "Varios", album = "Otro") }
        sync.replace(others + entity("999", title = "You", artist = "Ten Years After", album = "Cricklewood Green"))
        val results = library.search("you")
        assertEquals("You", results.tracks.first().title)
        assertEquals(LibraryConfig().searchResultLimit, results.tracks.size)
        assertEquals(listOf("Ten Years After"), library.search("ten years").artists.map { it.name })
    }

    @Test
    fun `search ignores accents and case and matches word prefixes`() = runTest {
        seed(
            entity("1", title = "Luz de Neón", artist = "Faros"),
            entity("2", title = "Marea alta", artist = "Café Tacvba", album = "Re"),
            entity("3", title = "Otra", artist = "Nadie"),
        )

        assertEquals(listOf("Luz de Neón"), library.search("luz de neon").tracks.map { it.title })
        assertEquals(listOf("Luz de Neón"), library.search("FAR").tracks.map { it.title })
        val cafe = library.search("cafe")
        assertEquals(listOf("Marea alta"), cafe.tracks.map { it.title })
        assertEquals(listOf("Café Tacvba"), cafe.artists.map { it.name })
    }

    @Test
    fun `a search with a spelling mistake finds what it sounds like in the library`() = runTest {
        seed(
            entity("1", title = "Ojos así", artist = "Shakira"),
            entity("2", title = "Crimen", artist = "Gustavo Cerati"),
        )

        val shakira = library.searchSimilar("shakria", strict = false)
        assertEquals(listOf("Ojos así"), shakira.tracks.map { it.title })
        assertEquals("shakira", shakira.similarTo)
        assertEquals("shakria", shakira.query)
        assertEquals(listOf("Crimen"), library.searchSimilar("gustabo serati", strict = false).tracks.map { it.title })
        assertTrue(library.searchSimilar("beethoven", strict = false).isEmpty)
    }

    @Test
    fun `search finds the playlists that have the song, with the song`() = runTest {
        val (luz, marea, otra) = seed(
            entity("1", title = "Luz de Neón", artist = "Faros"),
            entity("2", title = "Marea alta", artist = "Faros"),
            entity("3", title = "Otra", artist = "Nadie"),
        )
        val pato = playlists.create("pato")
        playlists.addTracks(pato, listOf(otra.id, luz.id), allowDuplicates = true)
        val mar = playlists.create("mar")
        playlists.addTracks(mar, listOf(marea.id), allowDuplicates = true)

        val hits = library.search("luz").playlistHits

        assertEquals(listOf("pato"), hits.map { it.playlist.name })
        assertEquals(listOf("Luz de Neón"), hits.single().tracks.map { it.title })
    }

    @Test
    fun `search with FTS operators or quotes does not crash`() = runTest {
        seed(entity("1", title = "Uno"))
        for (query in listOf("\"", "uno\" OR \"", "*", "-uno", "NEAR(uno)", "'; DROP TABLE tracks; --")) {
            library.search(query)
        }
        assertEquals(1, library.observeTrackCount().first())
    }

    @Test
    fun `album view is ordered by track number`() = runTest {
        seed(
            entity("1", title = "Tercera", albumId = 7, trackNumber = 3),
            entity("2", title = "Primera", albumId = 7, trackNumber = 1),
            entity("3", title = "Segunda", albumId = 7, trackNumber = 2),
            entity("4", title = "Otro álbum", albumId = 8, trackNumber = 1),
        )
        val album = library.observeTracks(TrackFilter.Album(7)).first()
        assertEquals(listOf("Primera", "Segunda", "Tercera"), album.map { it.title })
    }

    @Test
    fun `liked songs show up in the liked filter and dislike replaces like`() = runTest {
        val (a, b) = seed(entity("1", title = "A"), entity("2", title = "B"))

        library.setLiked(a.id, true)
        assertEquals(listOf("A"), library.observeTracks(TrackFilter.Liked).first().map { it.title })
        assertTrue(library.observeTracks(TrackFilter.All).first().first { it.id == a.id }.liked)

        library.setFeedback(a.id, Feedback.DISLIKE)
        assertEquals(Feedback.DISLIKE, library.observeFeedback(a.id).first())
        assertTrue(library.observeTracks(TrackFilter.Liked).first().isEmpty())

        library.setFeedback(a.id, null)
        assertEquals(null, library.observeFeedback(a.id).first())
        assertEquals(null, library.observeFeedback(b.id).first())
    }

    @Test
    fun `most played only counts listens of at least half the song`() = runTest {
        val (a, b, c) = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"))
        repeat(3) { listen(b, fraction = 0.9, at = it.toLong()) }
        repeat(5) { listen(c, fraction = 0.1, at = it.toLong()) } // saltos: no cuentan
        listen(a, fraction = 1.0, at = 10)

        assertEquals(listOf("B", "A"), library.observeMostPlayed(10).first().map { it.title })
        assertEquals(listOf("B", "A", "C"), library.observeTracks(TrackFilter.All, TrackSort.MOST_PLAYED).first().map { it.title })
    }

    @Test
    fun `recently played is ordered by the last listen`() = runTest {
        val (a, b) = seed(entity("1", title = "A"), entity("2", title = "B"))
        listen(a, 1.0, at = 100)
        listen(b, 1.0, at = 200)
        listen(a, 1.0, at = 300)
        assertEquals(listOf("A", "B"), library.observeRecentlyPlayed(10).first().map { it.title })
    }

    @Test
    fun `quality fields are read back`() = runTest {
        val track = seed(entity("1")).single()
        assertEquals(16, track.bitDepth)
        assertEquals(44_100, track.sampleRateHz)
        assertEquals("audio/flac", track.mimeType)
    }

    @Test
    fun `the Hi-Res filter also has the downloads, whose format is in their file`() = runTest {
        seed(
            entity("1", title = "Teléfono Hi-Res").copy(sampleRateHz = 96_000, bitDepth = 24),
            entity("2", title = "Teléfono CD"),
            entity("3", title = "Teléfono MP3").copy(mimeType = "audio/mpeg", sampleRateHz = 96_000),
        )
        download("Descarga 24 bits", DownloadedFile("a.flac", "audio/flac", 30_000_000, 1_600, 44_100, 24))
        download("Descarga 96 kHz", DownloadedFile("b.flac", "audio/flac", 30_000_000, 1_600, 96_000, 16))
        download("Descarga CD", DownloadedFile("c.flac", "audio/flac", 20_000_000, 900, 44_100, 16))
        download("Descarga Opus", DownloadedFile("d.webm", "audio/webm; codecs=opus", 3_000_000, 140, 96_000, null))
        download("A medias", file = null)

        val hiRes = library.observeTracks(TrackFilter.HiRes).first()

        assertEquals(listOf("Descarga 24 bits", "Descarga 96 kHz", "Teléfono Hi-Res"), hiRes.map { it.title })
    }

    @Test
    fun `a download shows the format of its file in the library, by id and in a playlist`() = runTest {
        val song = download("Descarga", DownloadedFile("a.flac", "audio/flac", 30_000_000, 1_600, 96_000, 24))
        val list = playlists.create("Mía")
        playlists.addTracks(list, listOf(song.id), allowDuplicates = true)

        val seen = listOf(
            library.observeTracks(TrackFilter.All).first().single(),
            library.getTracks(listOf(song.id)).single(),
            playlists.getEntries(list).single().track,
        )

        seen.forEach { assertEquals(QualityLevel.HI_RES to 30_000_000L, it.quality to it.sizeBytes) }
        library.setLiked(download("A medias", file = null).id, true)
        assertEquals("sin archivo no hay formato", null, library.observeTracks(TrackFilter.Liked).first().single().mimeType)
    }

    /** Una canción de YouTube descargada como [file]; null: todavía bajando. */
    private suspend fun download(title: String, file: DownloadedFile?): Track {
        val remote = RemoteTrack(TrackSource.YOUTUBE, "id-$title", title, "Artista", durationMs = 200_000)
        val song = RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO).upsert(listOf(remote)).single()
        val downloads = RoomDownloadStore(db.streamingDao(), Dispatchers.IO)
        downloads.markQueued(listOf(song.id))
        file?.let { downloads.markDone(song.id, it) }
        return song
    }

    @Test
    fun `liked songs keep the order the user chose and new likes go on top`() = runTest {
        val (a, b, c, d) = seed(entity("1", title = "A"), entity("2", title = "B"), entity("3", title = "C"), entity("4", title = "D"))
        // Marcadas en este orden: A primero, C al final (la más nueva va arriba).
        listOf(a, b, c).forEachIndexed { i, track ->
            db.signalDao().upsertFeedback(FeedbackEntity(track.id.value, FeedbackEntity.LIKE, at = 1_000L + i))
        }
        suspend fun liked() = library.observeTracks(TrackFilter.Liked).first().map { it.title }
        assertEquals(listOf("C", "B", "A"), liked())

        library.moveLiked(a.id, 0)
        assertEquals(listOf("A", "C", "B"), liked())
        library.moveLiked(c.id, 5) // fuera de rango: al final
        assertEquals(listOf("A", "B", "C"), liked())

        db.signalDao().upsertFeedback(FeedbackEntity(d.id.value, FeedbackEntity.LIKE, at = 2_000L))
        assertEquals(listOf("D", "A", "B", "C"), liked())
    }
}
