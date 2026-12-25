package dev.angel.sonora.core.data.importer

import dev.angel.sonora.core.domain.repository.ExportService
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceExportParserTest {

    private fun zip(vararg files: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }

    private val base = "Takeout/YouTube y YouTube Music"

    @Test
    fun `takeout in spanish with the new playlist format, library and liked music`() {
        val export = ServiceExportParser.read(
            zip(
                "$base/listas de reproducción/Para correr-videos.csv" to
                    "ID del video,Marca de tiempo de creación\r\nAAAAAAAAAAA,2024-01-01\r\nBBBBBBBBBBB,2024-01-02\r\n",
                "$base/listas de reproducción/Música que me gusta-videos.csv" to "Video ID,Time\nCCCCCCCCCCC,2024\n",
                "$base/música (biblioteca y subidas)/canciones de la biblioteca de música.csv" to
                    "Video ID,Song Title,Album Title,Artist Name 1,Artist Name 2\n" +
                    "AAAAAAAAAAA,\"Hips Don't Lie, en vivo\",Oral Fixation,Shakira,Wyclef Jean\n",
                "$base/comentarios/comentarios.csv" to "Video ID,Comment\nDDDDDDDDDDD,hola\n",
                "Takeout/Fotos/foto.jpg" to "no se lee",
            ),
            "takeout-20261124.zip",
        )!!
        assertEquals(ExportService.YOUTUBE_MUSIC, export.service)
        val names = export.playlists.map { it.name }
        assertTrue("Para correr" in names)
        assertTrue(ServiceExportParser.LIBRARY_NAME in names)
        // Los comentarios no son una lista.
        assertEquals(2, export.playlists.size)
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB"), export.playlists.first { it.name == "Para correr" }.songs.map { it.youtubeId })
        assertEquals(listOf("CCCCCCCCCCC"), export.liked.map { it.youtubeId })
        val known = export.known.getValue("AAAAAAAAAAA")
        assertEquals("Hips Don't Lie, en vivo", known.title)
        assertEquals("Shakira, Wyclef Jean", known.artist)
    }

    @Test
    fun `the shape of a real spanish takeout of november 2026`() {
        // Carpeta con espacio duro, listas "Nombre videos.csv", índice playlists.csv, Ver más tarde y la biblioteca de
        // YouTube Music con solo ID y título (sin artista). Datos inventados; la forma es la del Takeout del dueño.
        val dir = "Takeout/YouTube y YouTube Music"
        val export = ServiceExportParser.read(
            zip(
                "$dir/playlists/Musica videos.csv" to
                    "ID de video,Marca de tiempo de creación del video de la playlist\nJJJJJJJJJJJ,2025-01-01T00:00:00+00:00\n",
                "$dir/playlists/playlists.csv" to
                    "ID de playlist,Agregar los videos nuevos a la parte superior,Título de la playlist (original)\nPLabc,Sí,Musica\n",
                "$dir/playlists/Watch later videos.csv" to
                    "ID de video,Marca de tiempo de creación del video de la playlist\nKKKKKKKKKKK,2025\n",
                "$dir/music (library and uploads)/music library songs.csv" to "ID de video,Song Title\nJJJJJJJJJJJ,Angel's Fake\n",
                "$dir/historial de videos/historial de reproducciones.html" to "<html>no se lee</html>",
            ),
            "takeout-20261125T165449Z-1-001.zip",
        )!!
        assertEquals(listOf("Musica", "Watch later", ServiceExportParser.LIBRARY_NAME), export.playlists.map { it.name })
        // "Ver más tarde" se ofrece, pero desmarcada.
        assertEquals(listOf(true, false, true), export.playlists.map { it.suggested })
        assertEquals(listOf("JJJJJJJJJJJ"), export.playlists.first().songs.map { it.youtubeId })
        val known = export.known.getValue("JJJJJJJJJJJ")
        assertEquals("Angel's Fake", known.title)
        assertNull(known.artist)
    }

    @Test
    fun `the old takeout format names the playlist from its first block`() {
        val csv = "Playlist Id,Channel Id,Time Created,Time Updated,Title,Description,Visibility\n" +
            "PL123,UC1,2020,2021,Viaje 2019,,Private\n" +
            "\n" +
            "Video Id,Time Added\n" +
            "EEEEEEEEEEE,2020\n" +
            "basura,2020\n"
        val export = ServiceExportParser.read(zip("Takeout/YouTube and YouTube Music/playlists/viaje.csv" to csv), "t.zip")!!
        val list = export.playlists.single()
        assertEquals("Viaje 2019", list.name)
        assertEquals(listOf("EEEEEEEEEEE"), list.songs.map { it.youtubeId })
    }

    @Test
    fun `youtube music history gives titles and artists without the channel suffix`() {
        val history = """
            [{"header":"YouTube Music","title":"Watched Levitating","titleUrl":"https://music.youtube.com/watch?v=FFFFFFFFFFF",
              "subtitles":[{"name":"Dua Lipa - Topic"}]},
             {"header":"YouTube","title":"Watched un video","titleUrl":"https://www.youtube.com/watch?v=GGGGGGGGGGG"}]
        """.trimIndent()
        val export = ServiceExportParser.read(
            zip(
                "$base/historial/historial de reproducciones.json" to history,
                "$base/listas de reproducción/x-videos.csv" to "Video ID\nFFFFFFFFFFF\n",
            ),
            "t.zip",
        )!!
        val song = export.known.getValue("FFFFFFFFFFF")
        assertEquals("Levitating", song.title)
        assertEquals("Dua Lipa", song.artist)
        assertNull(export.known["GGGGGGGGGGG"])
    }

    @Test
    fun `youtube music history keeps every play with its time, oldest first`() {
        val history = """
            [{"header":"YouTube Music","title":"Watched Levitating","titleUrl":"https://music.youtube.com/watch?v=FFFFFFFFFFF",
              "subtitles":[{"name":"Dua Lipa - Topic"}],"time":"2024-05-02T10:00:00.000Z"},
             {"header":"YouTube Music","title":"Has visto Levitating","titleUrl":"https://music.youtube.com/watch?v=FFFFFFFFFFF",
              "subtitles":[{"name":"Dua Lipa - Topic"}],"time":"2024-05-01T10:00:00Z"},
             {"header":"YouTube Music","title":"Watched sin fecha","titleUrl":"https://music.youtube.com/watch?v=HHHHHHHHHHH"},
             {"header":"YouTube","title":"Watched un video","titleUrl":"https://www.youtube.com/watch?v=GGGGGGGGGGG",
              "time":"2024-05-03T10:00:00Z"}]
        """.trimIndent()
        val export = ServiceExportParser.read(zip("$base/historial/historial de reproducciones.json" to history), "t.zip")!!
        assertEquals(listOf(1_714_557_600_000L, 1_714_644_000_000L), export.history.map { it.atMs })
        assertEquals(listOf("FFFFFFFFFFF", "FFFFFFFFFFF"), export.history.map { it.song.youtubeId })
        assertEquals("Dua Lipa", export.history.first().song.artist)
        // Sin fecha no es una escucha que se pueda ubicar, pero el título sí sirve.
        assertEquals("sin fecha", export.known.getValue("HHHHHHHHHHH").title)
        assertEquals(false, export.isEmpty)
    }

    @Test
    fun `spotify playlists and saved songs`() {
        val playlists = """
            {"playlists":[{"name":"Gym","items":[
              {"track":{"trackName":"Titi Me Pregunto","artistName":"Bad Bunny","albumName":"Un Verano Sin Ti"}},
              {"track":null,"episode":{"episodeName":"Un pódcast"}}]}]}
        """.trimIndent()
        val library = """{"tracks":[{"artist":"Rosalía","album":"Motomami","track":"Despechá"}]}"""
        val export = ServiceExportParser.read(
            zip("Spotify Account Data/Playlist1.json" to playlists, "Spotify Account Data/YourLibrary.json" to library),
            "my_spotify_data.zip",
        )!!
        assertEquals(ExportService.SPOTIFY, export.service)
        val gym = export.playlists.single()
        assertEquals("Gym", gym.name)
        // El pódcast no es una canción.
        assertEquals(listOf("Titi Me Pregunto"), gym.songs.map { it.title })
        assertEquals("Bad Bunny", gym.songs.single().artist)
        assertEquals(listOf("Despechá"), export.liked.map { it.title })
    }

    @Test
    fun `a takeout of all of google still finds youtube after thousands of other files`() {
        // Como un Takeout de 25 GB: miles de JSON de Fotos y otros productos antes de la carpeta de YouTube.
        val photos = (1..4_000).map { "Takeout/Google Fotos/Álbum/IMG_$it.jpg.json" to """{"title":"IMG_$it"}""" }
        val youtube = "$base/listas de reproducción/Viaje-videos.csv" to "Video ID\nIIIIIIIIIII\n"
        val export = ServiceExportParser.read(zip(*(photos + youtube).toTypedArray()), "takeout-001.zip")!!
        assertEquals(listOf("IIIIIIIIIII"), export.playlists.single().songs.map { it.youtubeId })
    }

    @Test
    fun `only youtube and spotify files are read from a takeout`() {
        assertTrue(ServiceExportParser.isRelevant("Takeout/YouTube y YouTube Music/listas de reproducción/a.csv"))
        assertTrue(ServiceExportParser.isRelevant("Spotify Account Data/Playlist1.json"))
        assertTrue(ServiceExportParser.isRelevant("mis listas/fiesta.csv"))
        assertTrue(ServiceExportParser.isRelevant("Takeout/YouTube y YouTube Music/historial/historial de reproducciones.html"))
        assertFalse(ServiceExportParser.isRelevant("Takeout/YouTube y YouTube Music/historial/historial de búsquedas.html"))
        assertFalse("las ubicaciones pesan cientos de MB", ServiceExportParser.isRelevant("Takeout/Location History/Records.json"))
        assertFalse(ServiceExportParser.isRelevant("Takeout/archive_browser.html"))
        assertFalse(ServiceExportParser.isRelevant("Takeout/Google Fotos/IMG_1.jpg.json"))
        assertFalse(ServiceExportParser.isRelevant("Takeout/YouTube y YouTube Music/videos/mi video.mp4"))
    }

    @Test
    fun `a zip that is not an export is not taken as one`() {
        assertNull(ServiceExportParser.read(zip("fotos/a.json" to """{"x":1}""", "notas.csv" to "a,b\n1,2\n"), "otra.zip"))
    }

    @Test
    fun `a single playlist csv can be picked without the zip`() {
        val export = ServiceExportParser.read(
            ByteArrayInputStream("Video ID\nHHHHHHHHHHH\n".toByteArray()),
            "playlists/Fiesta-videos.csv",
        )!!
        assertEquals("Fiesta", export.playlists.single().name)
    }

    @Test
    fun `csv fields keep commas, quotes and line breaks`() {
        val rows = ServiceExportParser.Csv.parse("a,\"b, \"\"c\"\"\nd\",e\r\n\r\nf\n")
        assertEquals(listOf("a", "b, \"c\"\nd", "e"), rows[0])
        assertEquals(emptyList<String>(), rows[1])
        assertEquals(listOf("f"), rows[2])
    }

    @Test
    fun `any other app - a zip of csv lists, or one alone with whatever name the browser gave it`() {
        val exportify = "Track URI,Track Name,Artist Name(s),Track Duration (ms)\nspotify:track:1,Ruta 66,Los Viajeros;Invitada,240000\n"
        val zipped = ServiceExportParser.read(zip("viaje.csv" to exportify, "gym.csv" to exportify), "exportify.zip")!!
        assertEquals(ExportService.OTHER, zipped.service)
        assertEquals(listOf("viaje", "gym"), zipped.playlists.map { it.name })
        val song = zipped.playlists.first().songs.single()
        assertEquals("Los Viajeros, Invitada" to 240_000L, song.artist to song.durationMs)

        val table = "title,artist,uri\nLevitating,Dua Lipa,sonora://youtube/FFFFFFFFFFF\n"
        listOf("Mi lista.csv", "Mi lista.txt", "Mi lista").forEach { name ->
            val list = ServiceExportParser.read(ByteArrayInputStream(table.toByteArray()), name)!!.playlists.single()
            assertEquals("Mi lista", list.name)
            assertEquals("la que exportó Surco ya dice cuál es", "FFFFFFFFFFF", list.songs.single().youtubeId)
        }
    }

    @Test
    fun `an itunes text in utf 16 and an old m3u keep their accents`() {
        val itunes = "Name\tArtist\tTime\r\nCorazón\tFaros\t225\r\n".toByteArray(Charsets.UTF_16)
        val m3u = "#EXTM3U\r\n#EXTINF:225,Faros - Corazón\r\nC:\\Música\\1.mp3\r\n".toByteArray(charset("windows-1252"))
        listOf(itunes to "Noche.txt", m3u to "Noche.m3u").forEach { (bytes, name) ->
            val list = ServiceExportParser.read(ByteArrayInputStream(bytes), name)!!.playlists.single()
            assertEquals(name, "Corazón" to 225_000L, list.songs.single().let { it.title to it.durationMs })
        }
    }

    @Test
    fun `the history in html is read from the zip or alone`() {
        val page = """<div class="outer-cell"><p>YouTube Music<br></p><div>Has visto """ +
            """<a href="https://music.youtube.com/watch?v=FFFFFFFFFFF">Levitating</a><br><a href="x">Dua Lipa - Topic</a><br>2 may 2024, 10:00:00 UTC<br></div></div>"""
        val inZip = ServiceExportParser.read(zip("$base/historial/historial de reproducciones.html" to page), "t.zip")!!
        val alone = ServiceExportParser.read(ByteArrayInputStream(page.toByteArray()), "watch-history.html")!!
        listOf(inZip, alone).forEach { export ->
            assertEquals(ExportService.YOUTUBE_MUSIC, export.service)
            assertEquals(1_714_644_000_000L, export.history.single().atMs)
            assertEquals("Dua Lipa", export.history.single().song.artist)
        }
    }
}
