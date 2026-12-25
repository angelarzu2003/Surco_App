package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ListSearchTest {

    private fun song(id: Long, title: String, artist: String) = Track(
        id = TrackId(id),
        source = TrackSource.LOCAL,
        uri = "content://media/$id",
        title = title,
        artist = artist,
        album = "Álbum",
        albumId = null,
        durationMs = 200_000,
        trackNumber = null,
        year = null,
        genre = null,
        folder = null,
        mimeType = null,
        bitrateKbps = null,
        sampleRateHz = null,
        bitDepth = null,
        sizeBytes = null,
        artworkUri = null,
        dateAddedEpochSec = 0,
        liked = false,
    )

    private val search = ListSearch(
        listOf(
            song(1, "Canción de otoño", "Café Tacvba"),
            song(2, "Consolación", "Joji"),
            song(3, "Sol de abril", "Joji"),
            song(4, "$$$", "XXX"),
            song(5, "夜に駆ける", "YOASOBI"),
        ),
    )

    @Test
    fun `accents, case and the order of the words do not matter`() {
        assertEquals(listOf(0), search.find("cancion"))
        assertEquals(listOf(0), search.find("TACVBA otoño"))
        assertEquals(listOf(0), search.find("  cafe  tac "))
        assertEquals("en el orden de la lista", listOf(1, 2), search.find("joji"))
    }

    @Test
    fun `it looks at the beginning of each word`() {
        assertEquals(listOf(2), search.find("sol"))
        assertEquals(listOf(2), search.find("sol jo"))
        assertEquals(emptyList<Int>(), search.find("sol tacvba"))
    }

    @Test
    fun `symbols and other alphabets are found too`() {
        assertEquals(listOf(3), search.find("$$"))
        assertEquals(listOf(4), search.find("夜に"))
        assertEquals(emptyList<Int>(), search.find("   "))
    }
}
