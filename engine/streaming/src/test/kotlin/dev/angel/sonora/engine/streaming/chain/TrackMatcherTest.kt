package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.engine.streaming.download.DownloadFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMatcherTest {

    private val reference = RemoteTrack(TrackSource.YOUTUBE, "id", "Luz de Neón", "Faros", durationMs = 200_000)
    private val tolerance = 3_000L

    @Test
    fun `ignores accents, case, decorations and featured artists`() {
        assertTrue(TrackMatcher.sameSong(reference, "luz de neon (Official Video)", "FAROS", 201_000, tolerance))
        assertTrue(TrackMatcher.sameSong(reference, "Luz de neón feat. Alguien", "Faros, Otro", 199_000, tolerance))
    }

    @Test
    fun `the same artists in another order are the same`() {
        val duo = reference.copy(artist = "Faros, Marea")
        assertTrue(TrackMatcher.sameSong(duo, "Luz de Neón", "Marea & Faros", 200_000, tolerance))
        assertFalse(TrackMatcher.sameSong(duo, "Luz de Neón", "Marea & Otros", 200_000, tolerance))
    }

    @Test
    fun `a missing apostrophe is the same title`() {
        assertTrue(TrackMatcher.sameTitle(reference.copy(title = "Don't Stop"), reference.copy(title = "Dont Stop")))
    }

    @Test
    fun `a remix does not have the same title`() {
        assertTrue(TrackMatcher.sameTitle(reference, reference.copy(title = "Faros - Luz de neon (Official Video)")))
        assertFalse(TrackMatcher.sameTitle(reference, reference.copy(title = "Luz de Neón (Remix)")))
    }

    @Test
    fun `a video named artist - title is the same song only when that artist is the one before the dash`() {
        assertTrue(TrackMatcher.sameSong(reference, "Faros - Luz de Neón (Official Video)", "FarosVEVO", 200_000, tolerance))
        assertTrue(TrackMatcher.sameSong(reference, "Luz de Neón", "Faros", 200_000, tolerance))
        assertFalse(TrackMatcher.sameSong(reference, "Otro Grupo - Luz de Neón", "Faros", 200_000, tolerance))
        assertFalse(TrackMatcher.sameSong(reference, "Faros - Marea alta", "Faros", 200_000, tolerance))
    }

    @Test
    fun `rejects other songs and very different durations`() {
        assertFalse(TrackMatcher.sameSong(reference, "Marea alta", "Faros", 200_000, tolerance))
        assertFalse(TrackMatcher.sameSong(reference, "Luz de neón", "Faros", 260_000, tolerance))
        assertFalse(TrackMatcher.sameSong(reference, "Luz de neón", "Otro grupo", 200_000, tolerance))
    }

    @Test
    fun `download names come from the id, never from the title`() {
        assertEquals("youtube_dQw4w9WgXcQ", DownloadFiles.baseName(TrackSource.YOUTUBE, "dQw4w9WgXcQ"))
        // Separador "_" + seis caracteres no permitidos ("../../") convertidos en "_".
        assertEquals("audius_______etc", DownloadFiles.baseName(TrackSource.AUDIUS, "../../etc"))
        assertEquals("flac", DownloadFiles.extensionFor("audio/flac"))
        assertEquals("webm", DownloadFiles.extensionFor("audio/webm; codecs=\"opus\""))
        assertEquals("m4a", DownloadFiles.extensionFor("audio/mp4"))
        assertEquals("mp3", DownloadFiles.extensionFor(null))
    }
}
