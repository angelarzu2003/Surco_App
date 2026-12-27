package dev.angel.sonora.core.data.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.library.AudioTags
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MissingFormatsTest : QualityDatabaseTest() {

    @Test
    fun `a recovered download learns its quality and its length from its file`() = runTest {
        val song = recovered("uno.m4a", "audio/mp4")
        assertEquals(QualityLevel.UNKNOWN, level(song))
        files.contents["uno.m4a"] = AudioTags(durationMs = 237_000, mimeType = "audio/mp4", bitrateKbps = 129, sampleRateHz = 44_100)

        analysis.run()

        assertEquals(QualityLevel.STANDARD, level(song))
        assertEquals(237_000L, dao.track(song.id.value)?.durationMs)
        assertEquals("ya se puede buscar una mejor", listOf("uno.m4a" to QualityLevel.STANDARD), finder.asked)
    }

    @Test
    fun `a file that only tells its length is enough`() = runTest {
        val song = recovered("dos.webm", "audio/webm")
        files.contents["dos.webm"] = AudioTags(durationMs = 200_000)

        formats.read()

        assertEquals(QualityLevel.HIGH, level(song))
    }

    @Test
    fun `a recovered FLAC learns whether it is Hi-Res`() = runTest {
        val song = recovered("tres.flac", "audio/flac", durationMs = 200_000)
        assertEquals(QualityLevel.LOSSLESS, level(song))
        files.contents["tres.flac"] = AudioTags(durationMs = 200_000, sampleRateHz = 96_000, bitDepth = 24)

        formats.read()

        assertEquals(QualityLevel.HI_RES, level(song))
    }

    @Test
    fun `a FLAC that only knows its bits learns its frequency`() = runTest {
        val song = recovered("cuatro.flac", "audio/flac", durationMs = 200_000, kbps = 900, bits = 16)
        files.contents["cuatro.flac"] = AudioTags(durationMs = 200_000, sampleRateHz = 96_000, bitDepth = 16)

        formats.read()

        assertEquals(QualityLevel.HI_RES, level(song))
    }

    @Test
    fun `each file is asked once, and only when something is missing`() = runTest {
        recovered("mudo.m4a", "audio/mp4")
        recovered("cifrado.m4a.senc", "audio/mp4")
        recovered("completo.m4a", "audio/mp4", durationMs = 200_000, kbps = 128)
        seed(mp3("1", 128))

        formats.read()
        formats.read()

        assertEquals(listOf("mudo.m4a"), files.read)
    }

    private suspend fun level(song: Track) = dao.song(song.id.value)?.toSong()?.level

    /** Como la deja recuperar los datos al reinstalar: su archivo está, pero no se sabe cómo es. */
    private suspend fun recovered(file: String, mimeType: String, durationMs: Long = 0, kbps: Int? = null, bits: Int? = null): Track {
        val song = remotes.upsert(listOf(RemoteTrack(TrackSource.YOUTUBE, "id-$file", file, "Artista", durationMs = durationMs))).single()
        downloads.markQueued(listOf(song.id))
        downloads.markDone(song.id, DownloadedFile("/sdcard/Surco/$file", mimeType, 3_800_000, kbps, null, bits))
        return song
    }
}
