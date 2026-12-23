package dev.angel.sonora.core.data.online

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ProviderEvent
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnlineDataTest : DatabaseTest() {

    private val remote by lazy { RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO) }
    private val downloads by lazy { RoomDownloadStore(db.streamingDao(), Dispatchers.IO) }
    private val health by lazy { RoomProviderHealthStore(db.streamingDao(), Dispatchers.IO) }

    private val song = RemoteTrack(TrackSource.YOUTUBE, "wU26xVT_vBU", "One More Time", "Daft Punk", durationMs = 321_000)
    private val other = RemoteTrack(TrackSource.AUDIUS, "mzXmz1", "On The Floor", "Ciara Graves", durationMs = 180_000)

    @Test
    fun `saving online tracks keeps their order and reuses ids`() = runTest {
        val first = remote.upsert(listOf(song, other))
        val again = remote.upsert(listOf(other, song))

        assertEquals(listOf("One More Time", "On The Floor"), first.map { it.title })
        assertEquals(first.reversed().map { it.id }, again.map { it.id })
        assertEquals("sonora://youtube/wU26xVT_vBU", first.first().uri)
        assertEquals(first.first().id, remote.get(TrackSource.YOUTUBE, "wU26xVT_vBU")?.id)
    }

    @Test
    fun `a missing cover is filled in but an existing one is never replaced`() = runTest {
        val (bare, covered) = remote.upsert(listOf(song, other.copy(artworkUrl = "https://a/propia.jpg")))
        remote.setMissingArtwork(bare.id, "https://a/hallada.jpg")
        remote.setMissingArtwork(covered.id, "https://a/hallada.jpg")

        assertEquals("https://a/hallada.jpg", remote.get(song.source, song.sourceId)?.artworkUri)
        assertEquals("https://a/propia.jpg", remote.get(other.source, other.sourceId)?.artworkUri)
    }

    @Test
    fun `a library rescan never deletes online tracks`() = runTest {
        val saved = remote.upsert(listOf(song)).single()
        seed(entity("1"))
        sync.replace(emptyList())

        assertEquals(saved.id, remote.get(TrackSource.YOUTUBE, song.sourceId)?.id)
    }

    @Test
    fun `the library shows local files and downloads, not everything played online`() = runTest {
        seed(entity("1", title = "Local"))
        val (online, liked) = remote.upsert(listOf(song, other))
        library.setLiked(liked.id, true)

        assertEquals(listOf("Local"), library.observeTracks(TrackFilter.All).first().map { it.title })
        assertEquals(listOf("On The Floor"), library.observeTracks(TrackFilter.Liked).first().map { it.title })

        downloads.markQueued(listOf(online.id))
        downloads.markRunning(online.id, ProviderId.NEWPIPE, 5_000_000)
        downloads.markDone(
            online.id,
            DownloadedFile("/data/x/downloads/youtube_wU26xVT_vBU.webm", "audio/webm", 5_000_000, 132, 48_000, null),
        )

        assertEquals(listOf("Local", "One More Time"), library.observeTracks(TrackFilter.All).first().map { it.title }.sorted())
        assertEquals(2, library.observeTrackCount().first())
    }

    @Test
    fun `download lifecycle is reflected in the store`() = runTest {
        val track = remote.upsert(listOf(song)).single()
        downloads.markQueued(listOf(track.id))
        assertEquals(DownloadState.QUEUED, downloads.get(track.id)?.state)
        assertNull(downloads.file(track.id))

        downloads.markRunning(track.id, ProviderId.NEWPIPE, 1_000)
        downloads.updateProgress(track.id, 500)
        assertEquals(0.5f, downloads.get(track.id)?.progress)

        downloads.markFailed(track.id, "HTTP 403")
        assertEquals("HTTP 403", downloads.get(track.id)?.error)

        downloads.markQueued(listOf(track.id))
        downloads.markRunning(track.id, ProviderId.YTDLP, 1_000)
        downloads.markDone(track.id, DownloadedFile("/f.webm", "audio/webm", 1_000, 132, 48_000, null))
        assertEquals("/f.webm", downloads.file(track.id)?.path)
        assertEquals(listOf(DownloadState.DONE), downloads.observeAll().first().map { it.state })

        // Una descarga terminada no vuelve a la cola.
        downloads.markQueued(listOf(track.id))
        assertEquals(DownloadState.DONE, downloads.get(track.id)?.state)

        downloads.delete(track.id)
        assertTrue(downloads.observeAll().first().isEmpty())
    }

    @Test
    fun `orphan online tracks are pruned, the ones in use are kept`() = runTest {
        val (opened, liked) = remote.upsert(listOf(song, other))
        library.setLiked(liked.id, true)
        val future = System.currentTimeMillis() / 1000 + 60

        assertEquals(1, remote.pruneOrphans(future))
        assertNull(remote.get(TrackSource.YOUTUBE, song.sourceId))
        assertEquals(liked.id, remote.get(TrackSource.AUDIUS, other.sourceId)?.id)
        assertEquals("solo se borra lo que no se usa", opened.title, song.title)
    }

    @Test
    fun `tracks in the saved queue are not pruned`() = runTest {
        val (queued) = remote.upsert(listOf(song, other))
        val future = System.currentTimeMillis() / 1000 + 60

        assertEquals(1, remote.pruneOrphans(future, keep = setOf(queued.id.value)))
        assertEquals(queued.id, remote.get(TrackSource.YOUTUBE, song.sourceId)?.id)
        assertNull(remote.get(TrackSource.AUDIUS, other.sourceId))
    }

    @Test
    fun `provider events are kept for the window and pruned after it`() = runTest {
        health.record(ProviderEvent(ProviderId.NEWPIPE, atMs = 1_000, success = false, latencyMs = 3_000, error = "Tiempo agotado"))
        health.record(ProviderEvent(ProviderId.YTDLP, atMs = 5_000, success = true, latencyMs = 800))

        assertEquals(listOf(ProviderId.YTDLP), health.since(2_000).map { it.provider })
        health.deleteBefore(2_000)
        assertEquals(1, health.since(0).size)
    }
}
