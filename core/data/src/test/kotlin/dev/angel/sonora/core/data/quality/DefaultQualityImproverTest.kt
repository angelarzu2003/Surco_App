package dev.angel.sonora.core.data.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.library.PhoneDeletion
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.streaming.ImprovableSong
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import dev.angel.sonora.core.domain.streaming.VersionDownload
import dev.angel.sonora.core.testing.FakeSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DefaultQualityImproverTest : QualityDatabaseTest() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val work = FakeWork()
    private val settings = FakeSettingsRepository()
    private val improver by lazy {
        DefaultQualityImprover(
            dao,
            work,
            request,
            swapper,
            replaced,
            settings,
            analysis,
            network,
            downloads,
            downloader,
            Dispatchers.IO,
            scope,
        )
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun `the review counts every song by quality and only what can improve is pending`() = runTest {
        seed(entity("1"), entity("2"), mp3("3", 320), mp3("4", 192), mp3("5", 128), mp3("6", 128, "Mejorable"))

        val before = improver.review.first()
        val levels = mapOf(QualityLevel.LOSSLESS to 2, QualityLevel.HIGH to 1, QualityLevel.STANDARD to 1, QualityLevel.LOW to 2)
        assertEquals(levels, before.levels)
        assertEquals(listOf(6, 4, 0), listOf(before.songs, before.total, before.reviewed))
        assertFalse(before.finished)

        analysis.run()
        assertTrue(improver.review.first { it.reviewed == 4 }.finished)
    }

    @Test
    fun `songs that can improve come worst first, with their download`() = runTest {
        val (standard, low) = seed(mp3("1", 192, "Bien"), mp3("2", 128, "Mal"), mp3("3", 128, "Sin nada mejor"))
        finder.answers["Bien"] = listOf(opus("Bien"))
        finder.answers["Mal"] = listOf(opus("Mal"))
        analysis.run()

        val songs = improver.songs.first { it.size == 2 }
        assertEquals(listOf(low.id, standard.id), songs.map { it.track.id })
        assertTrue(songs.all { it.available })

        improver.improve(mapOf(low.id to songs.first().best()))
        val asked = awaitVersionOf(low.id)
        downloads.markQueued(listOf(asked))
        assertEquals(VersionDownload.Waiting, improver.songs.first { it.of(low.id).version != null }.of(low.id).version)

        downloads.markRunning(asked, ProviderId.NEWPIPE, totalBytes = 1_000)
        downloads.updateProgress(asked, 250)
        improver.songs.first { it.of(low.id).version == VersionDownload.Running(0.25f) }

        downloads.markFailed(asked, "HTTP 403")
        assertTrue("se puede volver a pedir", improver.songs.first { it.of(low.id).version == VersionDownload.Failed }.of(low.id).available)
    }

    @Test
    fun `once it finishes the new one is not offered, and an old one Android asks about is left over`() = runTest {
        phoneAnswer = PhoneDeletion.ASKS
        val old = improving()

        arrives(awaitVersionOf(old.id))

        assertEquals(listOf(old.id), improver.leftovers.first { it.isNotEmpty() }.map { it.id })
        assertEquals(emptyList<ImprovableSong>(), improver.songs.first { it.isEmpty() })
        val review = improver.review.first { it.levels == mapOf(QualityLevel.HIGH to 1) }
        assertEquals("cuenta una sola vez, ya mejorada", 1, review.songs)
    }

    @Test
    fun `without a good new file the old one is not offered to be deleted`() = runTest {
        phoneAnswer = PhoneDeletion.ASKS

        finishDownload(awaitVersionOf(improving().id))

        notes.first { it.isNotEmpty() }
        assertEquals(emptyList<Track>(), improver.leftovers.first())
    }

    /** Una canción cuya versión mejor se acaba de pedir. */
    private suspend fun improving(): Track {
        val old = seed(mp3("1", 128, "Una")).single()
        finder.answers["Una"] = listOf(opus("Una"))
        analysis.run()
        improver.start()
        improver.improve(mapOf(old.id to improver.songs.first { it.isNotEmpty() }.single().best()))
        return old
    }

    @Test
    fun `the status follows the work and the network it may use`() = runTest {
        seed(mp3("1", 128))
        work.phase.value = WorkPhase.WAITING
        assertEquals(ReviewStatus.RUNNING, improver.review.first { it.status != ReviewStatus.STOPPED }.status)

        network.isMetered.value = true
        settings.updateStreaming { it.copy(downloadOnWifiOnly = true) }
        improver.review.first { it.status == ReviewStatus.WAITING_NETWORK }

        settings.updateStreaming { it.copy(downloadOnWifiOnly = false) }
        improver.review.first { it.status == ReviewStatus.RUNNING }
    }

    @Test
    fun `searching again forgets what had nothing better`() = runTest {
        seed(mp3("1", 128, "Con mejor"), mp3("2", 128, "Sin mejor"))
        finder.answers["Con mejor"] = listOf(opus("Con mejor"))
        analysis.run()

        improver.analyze()
        assertEquals(2, improver.review.first().reviewed)
        improver.analyze(again = true)
        improver.review.first { it.reviewed == 1 }
        assertEquals(2, work.scheduled.value.size)

        improver.pause()
        assertEquals(1, work.cancelled)
    }

    @Test
    fun `it goes on when the app is opened again, unless it was paused`() = runTest {
        improver.resume()
        assertEquals("nunca se pidió", 0, work.resumed)

        improver.analyze()
        improver.resume()
        assertEquals(1, work.resumed)

        improver.pause()
        improver.resume()
        improver.resume(newSongs = true)
        assertEquals("la pausó el usuario", 1, work.resumed)
    }

    @Test
    fun `once finished only the songs that came later are searched, when the screen asks for them`() = runTest {
        seed(mp3("1", 128, "Una"))
        improver.analyze()
        assertTrue(analysis.run())

        improver.resume()
        assertEquals("ya había terminado", 0, work.resumed)

        improver.resume(newSongs = true)
        assertEquals(1, work.resumed)
        improver.resume()
        assertEquals("y si el teléfono la corta, también sigue", 2, work.resumed)
    }

    @Test
    fun `with only downloaded music it waits until that is turned off`() = runTest {
        improver.analyze()
        improver.start()
        network.downloadedOnly.subscriptionCount.first { it > 0 }

        network.downloadedOnly.value = true
        improver.resume()
        assertEquals(0, work.resumed)

        network.downloadedOnly.value = false
        work.resumes.first { it == 1 }
    }

    @Test
    fun `searching again repeats what was left halfway and keeps what it had`() = runTest {
        seed(mp3("1", 128, "A medias"))
        finder.answers["A medias"] = listOf(opus("A medias", kbps = 70))
        finder.halfway += "A medias"
        analysis.run()
        improver.review.first { it.finished }

        improver.analyze(again = true)

        improver.review.first { it.reviewed == 0 }
        assertEquals(1, improver.songs.first().size)
    }

    @Test
    fun `a new wifi rule is applied to a search that is under way`() = runTest {
        settings.updateStreaming { it.copy(downloadOnWifiOnly = true) }
        improver.start()
        // Hasta que el vigilante esté al pendiente del ajuste.
        settings.current.subscriptionCount.first { it > 0 }
        improver.analyze()
        work.phase.value = WorkPhase.WAITING

        settings.updateStreaming { it.copy(downloadOnWifiOnly = false) }

        work.scheduled.first { it == listOf(true, false) }
    }

    private suspend fun awaitVersionOf(id: TrackId): TrackId = dao.observeSongs()
        .first { rows -> rows.any { it.track.id == id.value && it.check?.newTrackId != null } }
        .first { it.track.id == id.value }
        .let { TrackId(checkNotNull(it.check?.newTrackId)) }

    private fun List<ImprovableSong>.of(id: TrackId) = first { it.track.id == id }

    private class FakeWork : QualityReviewWork {
        override val phase = MutableStateFlow(WorkPhase.STOPPED)

        /** Cada vez que se pidió empezar, y si era solo con Wi-Fi. */
        val scheduled = MutableStateFlow<List<Boolean>>(emptyList())
        var cancelled = 0

        /** Las veces que se pidió seguir. */
        val resumes = MutableStateFlow(0)
        val resumed: Int get() = resumes.value

        override fun schedule(wifiOnly: Boolean) = scheduled.update { it + wifiOnly }

        override fun resume(wifiOnly: Boolean) = resumes.update { it + 1 }

        override fun cancel() {
            cancelled++
        }
    }
}
