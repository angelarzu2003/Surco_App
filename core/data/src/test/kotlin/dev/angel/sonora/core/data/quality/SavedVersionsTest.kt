package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.QualityOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SavedVersionsTest {

    private val remote = RemoteTrack(
        source = TrackSource.YOUTUBE,
        sourceId = "wU26xVT_vBU",
        title = "One More Time",
        artist = "Daft Punk",
        album = "Discovery",
        durationMs = 321_000,
        artworkUrl = "https://i.example/portada.jpg",
        genre = "Electrónica",
    )
    private val opus = QualityOption(
        remote = remote,
        title = remote.title,
        artist = remote.artist,
        candidate = StreamCandidate(ProviderId.NEWPIPE, "https://caduca.example/audio?firma=1", "audio/webm; codecs=\"opus\"", 160, 48_000),
        sizeBytes = 6_400_000,
        sizeEstimated = true,
    )

    @Test
    fun `a saved version comes back the same, without its expiring address`() {
        val text = SavedVersions.encode(listOf(opus))

        assertFalse(text.orEmpty().contains("caduca.example"))
        val back = SavedVersions.decode(text).single()
        assertEquals(opus.copy(candidate = opus.candidate.copy(url = "", sizeBytes = 6_400_000)), back)
        assertEquals(QualityLevel.HIGH, back.candidate.quality)
    }

    @Test
    fun `nothing to save is null and nothing readable is an empty list`() {
        assertNull(SavedVersions.encode(emptyList()))
        assertNull("el archivo del teléfono no es una versión para bajar", SavedVersions.encode(listOf(opus.copy(remote = null))))
        assertEquals(emptyList<QualityOption>(), SavedVersions.decode(null))
        assertEquals(emptyList<QualityOption>(), SavedVersions.decode("{no es una lista"))
    }

    @Test
    fun `a source this version does not know is skipped`() {
        val other = SavedVersions.encode(listOf(opus)).orEmpty().replace("youtube", "fuente_del_futuro")

        assertEquals(emptyList<QualityOption>(), SavedVersions.decode(other))
    }
}
