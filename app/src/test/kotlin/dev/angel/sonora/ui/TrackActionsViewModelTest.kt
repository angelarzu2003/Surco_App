package dev.angel.sonora.ui

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.playback.SkippedSong
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.testing.FakeArtworkFixer
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.MainDispatcherRule
import dev.angel.sonora.core.testing.testTrack
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TrackActionsViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val playback = FakePlaybackController()
    private val library = FakeLibraryRepository()
    private val catalog = FakeOnlineCatalog()
    private val recommender = FakeRecommender()
    private val scanner = FakeLibraryScanner()
    private val network = FakeNetworkStatus()
    private val settings = FakeSettingsRepository()
    private val downloaded = mutableListOf<Track>()
    private var downloadedPreferred: StreamCandidate? = null
    private val downloader = object : Downloader {
        override suspend fun enqueue(tracks: List<Track>, preferred: StreamCandidate?) {
            downloaded += tracks
            downloadedPreferred = preferred
        }
        override suspend fun remove(track: Track) {
            downloaded -= track
        }
    }

    private fun viewModel() = TrackActionsViewModel(
        playback = playback,
        library = library,
        catalog = catalog,
        downloader = downloader,
        downloads = FakeDownloadStore(),
        recommender = recommender,
        scanner = scanner,
        artwork = FakeArtworkFixer(),
        infiniteMix = InfiniteMix(playback, recommender, library, downloader),
        settings = settings,
        network = network,
    )

    private fun online(id: Long, downloaded: Boolean = false) =
        testTrack(id).copy(source = TrackSource.YOUTUBE, uri = "sonora://youtube/v$id", downloaded = downloaded)

    private fun mix(vararg tracks: Track) =
        Mix("radio", MixKind.RADIO, "", tracks.map { Recommendation(it, RecommendationReason.Popular, 1f) })

    @Test
    fun `with network everything that was tapped goes to the queue`() = runTest {
        viewModel().play(listOf(testTrack(1), online(2)), startIndex = 1, shuffle = false)

        assertEquals(listOf("play(2,1,false)"), playback.calls)
    }

    @Test
    fun `without network a song that needs it is not played and the screen is told`() = runTest {
        network.canStream.value = false
        val model = viewModel()

        model.play(listOf(testTrack(1), online(2)), startIndex = 1, shuffle = false)

        assertTrue(playback.calls.isEmpty())
        assertEquals(ActionEvent.Unavailable, model.events.first())
    }

    @Test
    fun `without network only what plays offline is queued, starting at the tapped song`() = runTest {
        network.canStream.value = false

        viewModel().play(listOf(online(1), testTrack(2), online(3, downloaded = true)), startIndex = 2, shuffle = false)

        assertEquals("quedan dos y la elegida pasa a ser la segunda", listOf("play(2,1,false)"), playback.calls)
    }

    @Test
    fun `listening online again turns off downloaded only`() = runTest {
        settings.updateStreaming { it.copy(offlineMode = true) }

        viewModel().listenOnline()
        advanceUntilIdle()

        assertEquals(false, settings.current.value.streaming.offlineMode)
    }

    @Test
    fun `a radio with only its seed does not start`() = runTest {
        val seed = testTrack(1)
        recommender.radioResult = { mix(seed) }
        val model = viewModel()

        model.startRadio(seed)

        assertTrue(playback.calls.isEmpty())
        assertEquals(ActionEvent.RadioEmpty, model.events.first())
    }

    @Test
    fun `a radio that cannot be built says so instead of failing`() = runTest {
        recommender.radioResult = { throw IOException("sin red") }
        val model = viewModel()

        model.startRadio(testTrack(1))

        assertTrue(playback.calls.isEmpty())
        assertEquals(ActionEvent.RadioEmpty, model.events.first())
    }

    @Test
    fun `a song that would not open is told, not just skipped`() = runTest {
        val model = viewModel()

        playback.skipped.emit(SkippedSong("En la tarjeta", fileMissing = true))

        assertEquals(ActionEvent.SongSkipped("En la tarjeta", fileMissing = true), model.events.first())
    }

    @Test
    fun `a radio plays as a recommendation and names its seed`() = runTest {
        val seed = testTrack(1, title = "Semilla")
        recommender.radioResult = { mix(seed, testTrack(2), testTrack(3)) }
        val model = viewModel()

        model.startRadio(seed)

        assertEquals(listOf("play(3,0,false,${PlayOrigin.RECOMMENDATION})"), playback.calls)
        assertEquals(ActionEvent.RadioStarted("Semilla"), model.events.first())
    }

    @Test
    fun `play as radio starts the song and adds the rest when it is still the only one queued`() = runTest {
        val seed = testTrack(1)
        recommender.radioResult = { mix(seed, testTrack(2), testTrack(3)) }
        playback.setQueue(listOf(seed))

        viewModel().playAsRadio(seed, from = "home")

        assertEquals(listOf("play(1,0,false,${PlayOrigin.RECOMMENDATION})", "appendRecommended(2)"), playback.calls)
        assertEquals("home", playback.lastFrom)
    }

    @Test
    fun `play as radio leaves the queue alone if something else was put on meanwhile`() = runTest {
        val seed = testTrack(1)
        recommender.radioResult = { mix(seed, testTrack(2)) }
        playback.setQueue(listOf(testTrack(8), testTrack(9)))

        viewModel().playAsRadio(seed, from = null)

        assertEquals(listOf("play(1,0,false,${PlayOrigin.RECOMMENDATION})"), playback.calls)
    }

    @Test
    fun `online results are saved first and play from the one that was tapped`() = runTest {
        val results = listOf(
            RemoteTrack(TrackSource.YOUTUBE, "a", "Uno", "Artista", durationMs = 1_000),
            RemoteTrack(TrackSource.YOUTUBE, "b", "Dos", "Artista", durationMs = 1_000),
        )

        viewModel().playRemote(results, startIndex = 1, from = "search")

        assertEquals(listOf("play(2,1,false)"), playback.calls)
        assertEquals("search", playback.lastFrom)
    }

    @Test
    fun `downloading one song queues it and names it`() = runTest {
        val track = online(4).copy(title = "Para el viaje")
        val model = viewModel()

        model.download(listOf(track))

        assertEquals(listOf(track), downloaded)
        assertEquals(ActionEvent.DownloadStarted("Para el viaje"), model.events.first())
    }

    @Test
    fun `downloading a FLAC option saves the source and queues the selected format`() = runTest {
        val sourceId = "https://flacmusicfinder.top/s/hash/song.flac.html"
        val remote = RemoteTrack(
            source = TrackSource.OWNED_FLAC,
            sourceId = sourceId,
            title = "Song",
            artist = "Artist",
            durationMs = 180_000,
            downloadable = true,
        )
        val flac = StreamCandidate(
            provider = ProviderId.OWNED_FLAC,
            url = "https://hostuje.info/f-123.html",
            mimeType = "audio/flac",
            sampleRateHz = 44_100,
            bitDepth = 16,
        )
        val model = viewModel()

        model.downloadOption(remote, flac)

        val queued = downloaded.single()
        assertEquals(TrackSource.OWNED_FLAC, queued.source)
        assertEquals("sonora://owned_flac/$sourceId", queued.uri)
        assertEquals(flac, downloadedPreferred)
        assertEquals(ActionEvent.DownloadStarted("Song"), model.events.first())
    }

    @Test
    fun `songs deleted from the phone leave the queue from the end and the library is read again`() = runTest {
        val kept = testTrack(1)
        val gone = listOf(testTrack(2), testTrack(3))
        // Una en línea no se borra del teléfono: no cuenta ni sale de la cola.
        val remote = online(4)
        playback.setQueue(listOf(gone[0], kept, gone[1], remote))
        val model = viewModel()

        model.onDeletedFromDevice(gone + remote)

        // De atrás hacia adelante, para que los índices sigan valiendo.
        assertEquals(listOf("removeQueueItem(2)", "removeQueueItem(0)"), playback.calls)
        assertEquals(1, scanner.scans)
        assertEquals(ActionEvent.Deleted(2), model.events.first())
    }

    @Test
    fun `a song is not recommended for looking like itself`() = runTest {
        val seed = testTrack(1, title = "Marea alta", artist = "Faros")
        val similar = testTrack(2)
        val reason = RecommendationReason.SimilarTo(seed.title, seed.artist)
        recommender.reasons += mapOf(seed.id to reason, similar.id to reason)

        assertNull(viewModel().reason(seed))
        assertEquals(reason, viewModel().reason(similar))
    }
}
