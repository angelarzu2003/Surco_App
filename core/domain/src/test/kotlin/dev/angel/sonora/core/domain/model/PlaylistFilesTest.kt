package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistFilesTest {

    private fun track(id: Long, title: String, artist: String, durationMs: Long = 200_000, album: String = "Álbum") = Track(
        id = TrackId(id),
        source = TrackSource.LOCAL,
        uri = "content://media/external/audio/media/$id",
        title = title,
        artist = artist,
        album = album,
        albumId = null,
        durationMs = durationMs,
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

    private val library = listOf(
        track(1, "Luz de neón", "Faros", 215_000),
        track(2, "Marea alta", "Faros", 180_000),
        track(3, "Ruta 66", "Los Viajeros", 240_000),
        track(4, "Ruta 66", "Otra Banda", 150_000),
    )

    @Test
    fun `m3u export and import round trip keeps order and the playlist name`() {
        val text = PlaylistFiles.export("Para manejar", listOf(library[2], library[0]), PlaylistFormat.M3U)
        assertTrue(text.startsWith("#EXTM3U"))
        assertTrue(text.contains("#EXTINF:240,Los Viajeros - Ruta 66"))

        val parsed = PlaylistFiles.parse(text, "otra.m3u8")
        assertEquals("Para manejar", parsed.name)
        assertEquals(listOf(library[2], library[0]), PlaylistFiles.match(parsed.entries, library))
    }

    @Test
    fun `m3u from another player matches by artist and title ignoring accents and case`() {
        val text = """
            #EXTM3U
            #EXTINF:215,FAROS - Luz de Neon
            /storage/emulated/0/Music/Faros/01 Luz de neon.flac
            /storage/emulated/0/Music/Faros - Marea alta.mp3
            #EXTINF:100,Nadie - No existe
            /musica/no.mp3
        """.trimIndent()
        val parsed = PlaylistFiles.parse(text, "Viaje.m3u")
        assertEquals("Viaje", parsed.name)
        assertEquals(listOf(library[0], library[1], null), PlaylistFiles.match(parsed.entries, library))
    }

    @Test
    fun `file names are decoded and a loose percent does not break the import`() {
        val text = """
            #EXTM3U
            /musica/Faros%20-%20Luz%20de%20ne%C3%B3n.flac
            /musica/Faros - 100% Ruta.mp3
        """.trimIndent()
        val entries = PlaylistFiles.parse(text, "Viaje.m3u").entries
        assertEquals(listOf("Luz de neón", "100% Ruta"), entries.map { it.title })
        assertEquals(listOf("Faros", "Faros"), entries.map { it.artist })
    }

    @Test
    fun `csv round trip handles commas and quotes inside fields`() {
        val odd = track(9, "Hola, \"amigo\"", "Faros, y más", album = "Uno,\nDos")
        val text = PlaylistFiles.export("x", listOf(odd), PlaylistFormat.CSV)
        val parsed = PlaylistFiles.parse(text, "x.csv")
        assertEquals("Hola, \"amigo\"", parsed.entries.single().title)
        assertEquals(listOf(odd), PlaylistFiles.match(parsed.entries, listOf(odd)))
    }

    @Test
    fun `exportify csv uses the first artist and the duration picks between same titles`() {
        val text = "﻿\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Duration (ms)\"\n" +
            "\"spotify:track:1\",\"Ruta 66\",\"Otra Banda,Invitado\",\"151000\"\n" +
            "\"spotify:track:2\",\"Ruta 66\",\"\",\"239000\"\n"
        val parsed = PlaylistFiles.parse(text, "Spotify.csv")
        assertEquals("Spotify", parsed.name)
        assertEquals(listOf(library[3], library[2]), PlaylistFiles.match(parsed.entries, library))
    }

    @Test
    fun `a csv without a title column imports nothing`() {
        val parsed = PlaylistFiles.parse("a,b\n1,2\n", "raro.csv")
        assertTrue(parsed.entries.isEmpty())
        assertNull(PlaylistFiles.match(listOf(PlaylistFileEntry("Nada", "")), library).single())
    }
}
