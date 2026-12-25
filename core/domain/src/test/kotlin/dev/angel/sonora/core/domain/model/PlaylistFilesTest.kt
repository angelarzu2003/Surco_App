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

        val parsed = PlaylistFiles.parse(text, "otra.m3u8").single()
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
        val parsed = PlaylistFiles.parse(text, "Viaje.m3u").single()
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
        val entries = PlaylistFiles.parse(text, "Viaje.m3u").single().entries
        assertEquals(listOf("Luz de neón", "100% Ruta"), entries.map { it.title })
        assertEquals(listOf("Faros", "Faros"), entries.map { it.artist })
    }

    @Test
    fun `csv round trip handles commas and quotes inside fields`() {
        val odd = track(9, "Hola, \"amigo\"", "Faros, y más", album = "Uno,\nDos")
        val text = PlaylistFiles.export("x", listOf(odd), PlaylistFormat.CSV)
        val parsed = PlaylistFiles.parse(text, "x.csv").single()
        assertEquals("Hola, \"amigo\"", parsed.entries.single().title)
        assertEquals(listOf(odd), PlaylistFiles.match(parsed.entries, listOf(odd)))
    }

    @Test
    fun `exportify csv uses the first artist and the duration picks between same titles`() {
        val text = "﻿\"Track URI\",\"Track Name\",\"Artist Name(s)\",\"Duration (ms)\"\n" +
            "\"spotify:track:1\",\"Ruta 66\",\"Otra Banda,Invitado\",\"151000\"\n" +
            "\"spotify:track:2\",\"Ruta 66\",\"\",\"239000\"\n"
        val parsed = PlaylistFiles.parse(text, "Spotify.csv").single()
        assertEquals("Spotify", parsed.name)
        assertEquals(listOf(library[3], library[2]), PlaylistFiles.match(parsed.entries, library))
    }

    @Test
    fun `a csv without a title column imports nothing`() {
        assertTrue(PlaylistFiles.parse("a,b\n1,2\n", "raro.csv").isEmpty())
        assertNull(PlaylistFiles.match(listOf(PlaylistFileEntry("Nada", "")), library).single())
    }

    @Test
    fun `tune my music puts every pandora list and the thumbs up in one file`() {
        val text = "\uFEFFTrack name,Artist name,Album,Playlist name,Type,ISRC,Pandora - id\r\n" +
            "Luz de neón,Faros,Noche,Para correr,Playlist,MXA001,TR:1\r\n" +
            "\"Hola, amigo\",\"Faros, Invitada\",Día,Para correr,Playlist,,TR:2\r\n" +
            "Marea alta,Faros,,My Thumbs Up,Playlist,,TR:3\r\n" +
            "Ruta 66,Otra Banda,,,Favorite,,TR:4\r\n" +
            "Faros,Faros,,,Favorite Artist,,AR:1\r\n" +
            ",Faros,Noche,,Album,,AL:1\r\n" +
            "Marea alta,Faros,,Viaje,Playlist,,TR:3\r\n"
        val lists = PlaylistFiles.parse(text, "My Pandora Library.csv")
        assertEquals(listOf("Para correr" to false, null to true, "Viaje" to false), lists.map { it.name to it.liked })
        assertEquals(
            PlaylistFileEntry("Hola, amigo", "Faros, Invitada", album = "Día"),
            lists[0].entries[1],
        )
        assertEquals(listOf("Marea alta", "Ruta 66"), lists[1].entries.map { it.title })
    }

    @Test
    fun `soundiiz csv names the list after the file and understands its seconds`() {
        val text = "title,artist,album,isrc,platform,trackId,duration,addedDate,addedBy,url\n" +
            "Unholy,\"Sam Smith, Kim Petras\",Gloria,GBUM72205415,pandora,TR:9,157s,,,https://pandora.app.link/x\n"
        val list = PlaylistFiles.parse(text, "Fiesta.csv").single()
        assertEquals("Fiesta", list.name)
        assertEquals(PlaylistFileEntry("Unholy", "Sam Smith, Kim Petras", 157_000, album = "Gloria"), list.entries.single())
    }

    @Test
    fun `tables saved by a spanish excel, with tabs or with clock times are read too`() {
        fun durations(text: String) = PlaylistFiles.parse(text, "x.csv").single().entries.map { it.durationMs }
        assertEquals(listOf(225_000L, 3_723_000L), durations("Título;Artista;Duración\nUno;Faros;3:45\nDos;Faros;1:02:03\n"))
        assertEquals(listOf(225_000L, null), durations("Name\tArtist\tTime\r\nUno, dos\tFaros\t225\r\nTres\tFaros\t\r\n"))
        assertEquals(listOf(225_000L, 5_000L), durations("name,artist,duration_ms\nUno,Faros,225000\nDos,Faros,5000\n"))
    }

    @Test
    fun `a loose quote in a title does not swallow the songs after it`() {
        fun titles(text: String) = PlaylistFiles.parse(text, "x.txt").single().entries.map { it.title }
        val itunes = "Name\tArtist\tTime\r\nBlue Monday 12\" Mix\tFaros\t449\r\nUno\tFaros\t225\r\n" +
            "\"Heroes\"\tFaros\t200\r\nRa\"ro\tFaros\t90\r\nDos\tFaros\t100\r\n"
        assertEquals(listOf("Blue Monday 12\" Mix", "Uno", "Heroes", "Ra\"ro", "Dos"), titles(itunes))
        assertEquals(listOf("Hola, amigo", "Dos"), titles("artist,title\nFaros, \"Hola, amigo\"\nFaros,Dos\n"))
    }

    @Test
    fun `an artist with guests in the other app is still the one in your file`() {
        val entry = PlaylistFileEntry("Luz de neón", "Faros, Invitada")
        assertEquals(library[0], PlaylistFiles.match(listOf(entry), library).single())
    }
}
