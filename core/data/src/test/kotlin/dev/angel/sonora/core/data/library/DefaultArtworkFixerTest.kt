package dev.angel.sonora.core.data.library

import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.testing.FakeArtistGenreStore
import dev.angel.sonora.core.testing.FakeNetworkStatus
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DefaultArtworkFixerTest : DatabaseTest() {

    private val asked = mutableListOf<String>()
    private val dir: File = Files.createTempDirectory("artwork").toFile()
    private val store = ArtworkStore(dir)

    /**
     * Reconoce "Judas" (de Lady Gaga) y el archivo de y2mate de "Aftermath" (de Caravan Palace); "Sin red" y "Caída…"
     * fallan; lo demás no existe.
     */
    private val search = object : ArtworkSearch {
        override suspend fun identify(query: SongQuery): SongMatch? {
            asked += query.title
            return when {
                query.title == "Judas" -> SongMatch("Judas", "Lady Gaga", "Born This Way", "https://cdn/born-this-way.jpg")

                query.title.contains(
                    "caravan_palace_aftermath",
                ) -> SongMatch("Aftermath", "Caravan Palace", "<|°_°|>", "https://cdn/robot-face.jpg")

                query.title == "Sin red" || query.title.startsWith("Caída") -> throw IOException("sin red")

                query.title == "Respuesta rara" -> throw IllegalArgumentException("JSON inesperado")

                query.title.startsWith("Solo miniatura") -> SongMatch(query.title, "Alguien", "", "https://cdn/tiny.jpg")

                // Reconocida en iTunes, que también da el género.
                query.title == "Ella baila sola" -> SongMatch(
                    title = "Ella Baila Sola",
                    artist = "Eslabon Armado, Peso Pluma",
                    album = "Desvelado",
                    artworkUrl = "https://cdn/desvelado.jpg",
                    genre = "Música Mexicana",
                )

                else -> null
            }
        }

        override suspend fun download(url: String): ByteArray = url.toByteArray()

        // Ningún catálogo la tiene más grande que una miniatura.
        override suspend fun bestArtwork(match: SongMatch): ByteArray? {
            if ("tiny" in match.artworkUrl) return null
            return download(match.artworkUrl)
        }

        override suspend fun candidates(text: String, limit: Int): List<SongMatch> = emptyList()
    }

    /** Lo que "escucha" el reconocimiento por sonido, por id de MediaStore. */
    private val heard = mutableMapOf<String, SongMatch>()

    private var scheduled = mutableListOf<Long>()

    /** [embedded]: id de MediaStore → la imagen que trae el archivo adentro. */
    private fun fixer(online: Boolean = true, embedded: Map<String, ByteArray> = emptyMap()) = DefaultArtworkFixer(
        trackDao = db.trackDao(),
        search = search,
        store = store,
        probe = { uri -> embedded[uri.substringAfterLast('/')] },
        network = FakeNetworkStatus(online),
        config = StreamingConfig(artworkLookupInterval = Duration.ZERO),
        scheduler = { scheduled += it },
        sound = { sourceId, _ -> heard[sourceId] },
        io = Dispatchers.IO,
        genres = genres,
    )

    private val genres = FakeArtistGenreStore()

    @Test
    fun `the genre the catalog gives is learned for the artist of the file and of the catalog`() = runTest {
        sync.replace(listOf(entity("1", title = "Ella baila sola", artist = "Eslabon Armado", album = "")))
        fixer().run()
        assertEquals("Música Mexicana", genres.genres["eslabon armado"])
        assertEquals("Música Mexicana", genres.genres["eslabon armado, peso pluma"])
    }

    private suspend fun tracks(): List<Track> = library.observeTracks(TrackFilter.All).first()

    private suspend fun song(id: String): Track = tracks().first { it.uri.endsWith("/$id") }

    /** El archivo guardado en el teléfono para esa canción. */
    private suspend fun savedFile(id: String): File = File(requireNotNull(song(id).artworkUri).toUri().path!!)

    @Test
    fun `every song is checked one by one, linked to its cover and renamed, and it survives a rescan`() = runTest {
        val scanned = listOf(
            entity("1", title = "Judas", album = "Born This Way").copy(artworkUri = "content://albumart/1"),
            entity("2", title = "y2mate.com - caravan_palace_aftermath_imCd-m32oAs", artist = "", album = "Download", folder = "Download/")
                .copy(artworkUri = "content://albumart/9"),
            entity(
                "3",
                title = "Mix A 120",
                artist = "",
                album = "Download",
                folder = "Download/",
            ).copy(artworkUri = "content://albumart/9"),
            entity(
                "4",
                title = "Nota de voz",
                artist = "",
                album = "Download",
                folder = "Download/",
            ).copy(artworkUri = PhoneCover.unchecked(9)),
            entity("5", title = "Con carátula", album = "Su álbum").copy(artworkUri = "content://albumart/5"),
        )
        sync.replace(scanned)
        val fixer = fixer(embedded = mapOf("3" to byteArrayOf(7), "5" to byteArrayOf(5)))
        val progress = mutableListOf<Pair<Int, Int>>()
        fixer.run { done, total -> progress += done to total }

        assertEquals((1..5).map { it to 5 }, progress) // todas, no solo las que no tenían carátula
        assertEquals(ArtworkFixState.Done(found = 2, defaulted = 1, pending = 0, own = 2), fixer.state.value)
        assertFalse("Con carátula" in asked) // bien etiquetada y con su propia imagen

        assertArrayEquals("https://cdn/born-this-way.jpg".toByteArray(), savedFile("1").readBytes())
        assertEquals("Judas" to "Artista", song("1").title to song("1").artist) // con etiquetas, su nombre se respeta
        val aftermath = song("2")
        assertEquals(listOf("Aftermath", "Caravan Palace", "<|°_°|>"), listOf(aftermath.title, aftermath.artist, aftermath.album))
        assertArrayEquals("https://cdn/robot-face.jpg".toByteArray(), savedFile("2").readBytes())
        assertArrayEquals(byteArrayOf(7), savedFile("3").readBytes()) // su propia imagen, no la de la carpeta
        assertEquals(null, song("4").artworkUri) // la nota: la de su carpeta no está revisada
        assertEquals("content://albumart/5", song("5").artworkUri)

        sync.replace(scanned) // un reescaneo vuelve a escribir las filas
        assertEquals("Aftermath", song("2").title)
        assertTrue(savedFile("2").isFile)
        assertEquals(null, song("4").artworkUri)
    }

    @Test
    fun `a song that nobody recognizes keeps the cover of its folder`() = runTest {
        // Antes se quedaba con la nota: buscar las de todas quitaba portadas buenas.
        val songs = (1..3).map { entity("$it", title = "Mix $it", artist = "", album = "Disco", folder = "Music/Disco/") }
        sync.replace(songs)
        db.trackDao().setLocalArtwork("1", PhoneCover.of("1"))
        db.trackDao().setLocalArtwork("2", PhoneCover.of("1"))
        val fixer = fixer(embedded = mapOf("2" to byteArrayOf(2)))
        fixer.run(since = 1)
        assertEquals(ArtworkFixState.Done(found = 0, defaulted = 1, own = 2), fixer.state.value)
        assertEquals(PhoneCover.of("1"), song("1").artworkUri)
        assertArrayEquals("la suya, no la de la carpeta", byteArrayOf(2), savedFile("2").readBytes())
        assertEquals(null, song("3").artworkUri)

        fixer.run(since = 1) // el mismo trabajo, reanudado
        assertEquals(ArtworkFixState.Done(found = 0, defaulted = 1, own = 2), fixer.state.value)
    }

    @Test
    fun `a cover downloaded by an earlier version is not left pointing to a deleted image`() = runTest {
        sync.replace(listOf(entity("1", title = "Mix A 120", album = "")))
        val old = File(dir, "vieja.jpg").apply { writeText("x") }.toUri().toString()
        db.trackDao().upsertArtworkOverride(ArtworkOverrideEntity("1", old, 0, found = true, version = 1))
        db.trackDao().setLocalArtwork("1", old)
        fixer().run(since = 1)
        assertEquals(null, song("1").artworkUri)
        assertFalse(File(dir, "vieja.jpg").exists())
    }

    @Test
    fun `a song recognized without a usable cover is also tried by its sound`() = runTest {
        sync.replace(listOf(entity("1", title = "Solo miniatura 1", artist = "", album = "")))
        heard["1"] = SongMatch("Yo Estoy Happy", "Barak", "Single", "https://cdn/barak.jpg", renameSuggested = true)
        assertEquals(ArtworkLookup.FOUND, fixer().findFor(song("1")))
        assertEquals("Yo Estoy Happy" to "Barak", song("1").let { it.title to it.artist })
    }

    @Test
    fun `a song with only tiny covers is settled like one not found instead of pausing the search`() = runTest {
        // Antes cada una contaba como falla de red: con diez seguidas la búsqueda se pausaba y se reintentaba después.
        sync.replace((1..12).map { entity("$it", title = "Solo miniatura $it", album = "") })
        val fixer = fixer()
        assertTrue(fixer.run())
        assertEquals(ArtworkFixState.Done(found = 0, defaulted = 12, pending = 0, own = 0), fixer.state.value)

        asked.clear()
        fixer.run(since = 0)
        assertTrue("ya revisadas, no se vuelven a buscar: $asked", asked.isEmpty())
    }

    @Test
    fun `the total is the same as the library's, downloaded online songs included`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas", album = "")))
        db.trackDao().upsert(listOf(entity("yt1", title = "En línea").copy(source = "youtube", uri = "sonora://youtube/yt1")))
        val online = db.trackDao().idsForSource("youtube").single().id
        db.streamingDao().upsertDownload(DownloadEntity(online, DownloadEntity.DONE, "a.opus", 1, 1, null, null, null, null, null, null, 0))
        val progress = mutableListOf<Pair<Int, Int>>()
        val fixer = fixer()
        fixer.run { done, total -> progress += done to total }
        assertEquals(listOf(1 to 2, 2 to 2), progress)
        assertEquals(ArtworkFixState.Done(found = 2, defaulted = 0), fixer.state.value)
        assertEquals(listOf("Judas"), asked)
    }

    @Test
    fun `a song whose name says nothing is recognized by its sound, and gets its original name`() = runTest {
        sync.replace(listOf(entity("1", title = "YO ESTOY JAPI", artist = "", album = "")))
        heard["1"] = SongMatch("Yo Estoy Happy", "Barak", "Single", "https://cdn/barak.jpg", renameSuggested = true)
        val fixer = fixer()
        fixer.run()
        assertEquals(ArtworkFixState.Done(found = 1, defaulted = 0), fixer.state.value)
        assertEquals("Yo Estoy Happy" to "Barak", song("1").title to song("1").artist)
        assertArrayEquals("https://cdn/barak.jpg".toByteArray(), savedFile("1").readBytes())
    }

    @Test
    fun `a tagged song with a messy name is renamed too, a clean one is not`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas", album = ""), entity("2", title = "Despacito (Official Video)", album = "")))
        heard["2"] = SongMatch("Despacito", "Luis Fonsi", "Vida", "https://cdn/vida.jpg", renameSuggested = true)
        fixer().run()
        assertEquals("Judas" to "Artista", song("1").title to song("1").artist)
        assertEquals("Despacito" to "Luis Fonsi", song("2").title to song("2").artist)
    }

    @Test
    fun `a song chosen by hand gets that cover and that name`() = runTest {
        val (mix) = seed(entity("1", title = "Mix A 120", artist = ""))
        val chosen = SongMatch("Aftermath", "Caravan Palace", "<|°_°|>", "https://cdn/robot-face.jpg")
        assertEquals(ArtworkLookup.FOUND, fixer().choose(mix, chosen))
        assertEquals("Aftermath" to "Caravan Palace", song("1").title to song("1").artist)
        assertArrayEquals("https://cdn/robot-face.jpg".toByteArray(), savedFile("1").readBytes())
    }

    @Test
    fun `a new search checks again the songs without a match, a resumed one does not`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas", album = ""), entity("2", title = "Mix A 120", album = "")))
        fixer().run(since = 1)
        asked.clear()

        fixer().run(since = 1) // el mismo trabajo, reanudado
        assertEquals(emptyList<String>(), asked)

        fixer().run(since = System.currentTimeMillis() + 1) // otra búsqueda pedida por el usuario
        assertEquals(listOf("Mix A 120"), asked) // la reconocida no se vuelve a buscar
    }

    @Test
    fun `a failed lookup is retried next time`() = runTest {
        sync.replace(listOf(entity("1", title = "Sin red", album = ""), entity("2", title = "Judas", album = "")))
        val fixer = fixer()
        fixer.run(since = 1)
        assertEquals(ArtworkFixState.Done(found = 1, defaulted = 0, pending = 1), fixer.state.value)
        asked.clear()
        fixer.run(since = 1)
        assertEquals(listOf("Sin red"), asked)
    }

    @Test
    fun `songs of the same album share one lookup and one image`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas", album = "Born This Way"), entity("2", title = "Marry", album = "Born This Way")))
        fixer().run()
        assertEquals(listOf("Judas"), asked)
        assertEquals(song("1").artworkUri, song("2").artworkUri)
        assertEquals(1, dir.listFiles()!!.size)
    }

    @Test
    fun `songs checked by an earlier version are checked again, and unused images are deleted`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas", album = ""), entity("2", title = "Mix A 120", album = "")))
        db.trackDao().upsertArtworkOverride(ArtworkOverrideEntity("1", "https://cdn/born-this-way.jpg", 0))
        db.trackDao().upsertArtworkOverride(ArtworkOverrideEntity("2", null, Long.MAX_VALUE))
        File(dir, "huerfana.jpg").writeText("x")
        fixer().run(since = 1)
        assertEquals(listOf("Judas", "Mix A 120"), asked)
        assertTrue(song("1").artworkUri!!.startsWith("file:"))
        assertFalse(File(dir, "huerfana.jpg").exists())
    }

    @Test
    fun `one song from the menu replaces even its own artwork and gets its original name`() = runTest {
        val (judas, y2mate) = seed(
            entity("1", title = "Judas", album = "").copy(artworkUri = "content://albumart/1"),
            entity("2", title = "y2mate.com - caravan_palace_aftermath_imCd-m32oAs", artist = ""),
        )
        assertEquals(ArtworkLookup.FOUND, fixer(embedded = mapOf("1" to byteArrayOf(1))).findFor(judas))
        assertTrue(song("1").artworkUri!!.startsWith("file:"))
        assertEquals(ArtworkLookup.FOUND, fixer().findFor(y2mate))
        assertEquals("Aftermath", song("2").title)
        val (mix) = seed(entity("3", title = "Mix A 120"))
        assertEquals(ArtworkLookup.NOT_FOUND, fixer().findFor(mix))
        assertEquals(ArtworkLookup.OFFLINE, fixer(online = false).findFor(judas))
    }

    @Test
    fun `an odd answer skips that song only, and it is reported as pending`() = runTest {
        sync.replace(listOf(entity("1", title = "Respuesta rara", album = ""), entity("2", title = "Judas", album = "")))
        val fixer = fixer()
        assertTrue(fixer.runAll(since = 1))
        assertEquals(ArtworkFixState.Done(found = 1, defaulted = 0, pending = 1), fixer.state.value)
    }

    @Test
    fun `many failures in a row pause the search and it resumes where it stopped`() = runTest {
        // En el orden de la biblioteca (por título): "Caída 01" … "Caída 12" y "Judas" al final.
        val songs = (1..12).map { entity("$it", title = "Caída %02d".format(it), album = "") } + entity("13", title = "Judas", album = "")
        sync.replace(songs)
        val fixer = fixer()
        assertFalse(fixer.runAll(since = 1))
        assertEquals(ArtworkFixState.Paused(done = 10, total = 13), fixer.state.value)
        assertEquals(null, song("13").artworkUri) // no se llegó a ella

        asked.clear()
        fixer.runAll(since = 1)
        assertEquals("Caída 01", asked.first()) // las fallidas se reintentan
    }

    @Test
    fun `starting from settings schedules the background work`() = runTest {
        val fixer = fixer()
        fixer.start()
        assertEquals(1, scheduled.size)
        assertTrue(scheduled.single() > 0)
        assertTrue(fixer.state.value is ArtworkFixState.Running)
        fixer(online = false).start()
        assertEquals(1, scheduled.size)
    }

    @Test
    fun `without a connection nothing is touched`() = runTest {
        sync.replace(listOf(entity("1", title = "Judas")))
        val fixer = fixer(online = false)
        fixer.run()
        assertEquals(ArtworkFixState.Offline, fixer.state.value)
        assertEquals(emptyList<String>(), asked)
    }
}
