package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.model.TrackFilter
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneCoverCheckTest : DatabaseTest() {

    /** Lo que hay en el teléfono, por id de MediaStore. */
    private val pictures = object : SongPictures {
        /** Id → la imagen que trae el archivo. */
        val own = HashMap<String, Int>()
        val unreadable = HashSet<String>()

        /** Canciones con una imagen en su carpeta que se llama como portada. */
        val named = HashSet<String>()

        /** Canciones con una imagen cuadrada en su carpeta. */
        val square = HashSet<String>()
        val opened = CopyOnWriteArrayList<String>()

        override fun own(uri: String): OwnPicture {
            val id = uri.substringAfterLast('/')
            opened += id
            return when (id) {
                in unreadable -> OwnPicture.Unknown
                in own -> OwnPicture.Found(own.getValue(id))
                else -> OwnPicture.None
            }
        }
        override fun hasNamedCover(uri: String) = uri.substringAfterLast('/') in named
        override fun isSquare(uri: String) = uri.substringAfterLast('/') in square
    }

    private val check by lazy { PhoneCoverCheck(db, db.trackDao(), pictures, Dispatchers.IO) }

    /** Como la da MediaStore: la portada es la de su "álbum", sin revisar. */
    private fun phone(id: String, artist: String, album: String, albumId: Long, folder: String) =
        entity(id, artist = artist, album = album, albumId = albumId, folder = folder).copy(artworkUri = PhoneCover.unchecked(albumId))

    /** Sin etiquetas: Android le pone de álbum el nombre de la carpeta. */
    private fun untagged(id: String, folder: String = "Music/Viaje/", albumId: Long = 7) =
        phone(id, artist = "", album = folder.trimEnd('/').substringAfterLast('/'), albumId = albumId, folder = folder)

    private suspend fun covers(): Map<String, String?> =
        library.observeTracks(TrackFilter.All).first().associate { it.uri.substringAfterLast('/') to it.artworkUri }

    private suspend fun checked(vararg songs: TrackEntity): Map<String, String?> {
        sync.replace(songs.toList())
        check.run()
        return covers()
    }

    @Test
    fun `a personal photo next to songs without tags is not their cover`() = runTest {
        // La foto no es cuadrada ni se llama como portada.
        assertEquals(mapOf("1" to null, "2" to null, "3" to null), checked(untagged("1"), untagged("2"), untagged("3")))
    }

    @Test
    fun `until it is checked the photo is not shown, and the cover of an album is`() = runTest {
        sync.replace(listOf(untagged("1"), phone("2", "Camila", "Dejarte de amar", 5, "Music/")))
        assertEquals(mapOf("1" to null, "2" to PhoneCover.unchecked(5)), covers())
    }

    @Test
    fun `a square photo is not a cover either when nothing says it belongs to an album`() = runTest {
        pictures.square += listOf("1", "2", "3")
        val songs = arrayOf(untagged("1"), phone("2", "Uno", "Disco uno", 1, "Music/"), phone("3", "Dos", "Disco dos", 2, "Music/"))
        assertEquals(mapOf("1" to null, "2" to null, "3" to null), checked(*songs))
    }

    @Test
    fun `without tags each song shows its own picture, not the one of its neighbour`() = runTest {
        pictures.own += mapOf("1" to 11, "2" to 22)
        val covers = checked(untagged("1"), untagged("2"), untagged("3"))
        assertEquals(mapOf("1" to PhoneCover.of("1"), "2" to PhoneCover.of("2"), "3" to null), covers)
    }

    @Test
    fun `the songs of an album share its cover, also the one that brings none`() = runTest {
        pictures.own += mapOf("1" to 11, "2" to 11, "4" to 44)
        // Muchos guardan cada disco en una carpeta con su nombre: sigue siendo un álbum.
        fun song(id: String) = phone(id, "Camila", "Dejarte de amar", 5, "Music/Camila/Dejarte de Amar/")
        val covers = checked(song("1"), song("2"), song("3"), song("4"))
        val album = PhoneCover.of("1")
        assertEquals(mapOf("1" to album, "2" to album, "3" to album, "4" to PhoneCover.of("4")), covers)
    }

    @Test
    fun `an image of the folder counts when it is named as a cover or the folder is a single album`() = runTest {
        pictures.square += listOf("1", "3", "5")
        pictures.named += listOf("1", "4")
        val covers = checked(
            untagged("1", "Music/Disco sin etiquetas/", 1),
            untagged("2", "Music/Disco sin etiquetas/", 1),
            phone("3", "Grupo", "Disco", 3, "Music/Grupo/"),
            // Se llama como portada, pero la que da Android es otra: no es cuadrada.
            phone("4", "Otro", "Disco", 4, "Music/Otro/"),
            // El mismo nombre de carpeta y varios artistas: no es un disco.
            phone("5", "A", "Varias", 5, "Music/Varias/"),
            phone("6", "B", "Varias", 5, "Music/Varias/"),
        )
        val untaggedAlbum = PhoneCover.of("1")
        assertEquals(
            mapOf("1" to untaggedAlbum, "2" to untaggedAlbum, "3" to PhoneCover.of("3"), "4" to null, "5" to null, "6" to null),
            covers,
        )
    }

    @Test
    fun `a file that cannot be opened now is checked the next time`() = runTest {
        pictures.own["1"] = 11
        pictures.unreadable += "1"
        checked(untagged("1"))
        assertTrue("sigue sin revisar", db.trackDao().hasUncheckedCovers())

        pictures.unreadable.clear()
        assertEquals(PhoneCover.of("1"), checked(untagged("1"))["1"])
        assertFalse(db.trackDao().hasUncheckedCovers())
    }

    @Test
    fun `each file is opened once, and a new song of the album shares its cover`() = runTest {
        pictures.own += mapOf("1" to 11, "2" to 11)
        fun song(id: String) = phone(id, "Camila", "Dejarte de amar", 5, "Music/")
        checked(song("1"), untagged("9"))
        checked(song("1"), untagged("9"))
        assertEquals(listOf("1", "9"), pictures.opened.sorted())

        assertEquals(PhoneCover.of("1"), checked(song("1"), song("2"), untagged("9"))["2"])
        assertEquals(1, pictures.opened.count { it == "9" })
    }

    @Test
    fun `asking to scan again finds the cover that was added to the folder later`() = runTest {
        assertNull(checked(untagged("1"))["1"])
        pictures.named += "1"
        pictures.square += "1"

        assertNull("leer la música sola no vuelve a abrir los archivos", checked(untagged("1"))["1"])
        check.run(again = true)
        assertEquals(PhoneCover.of("1"), covers()["1"])
    }

    @Test
    fun `the cover that the search put is not touched`() = runTest {
        pictures.own["1"] = 11
        db.trackDao().upsertArtworkOverride(ArtworkOverrideEntity("1", "file:///portada.jpg", 1, found = true, version = 3))
        assertEquals(mapOf("1" to "file:///portada.jpg"), checked(untagged("1")))

        check.run(again = true)
        assertEquals(mapOf("1" to "file:///portada.jpg"), covers())
    }

    /** Hasta la 3.0.2, buscar las carátulas de todas dejaba sin la de su carpeta a las que no reconocía. */
    @Test
    fun `asking to scan again brings back the folder cover that an earlier search removed`() = runTest {
        pictures.named += "1"
        pictures.square += listOf("1", "2")
        assertEquals(PhoneCover.of("1"), checked(untagged("1"))["1"])
        listOf("1", "2").forEach { db.trackDao().upsertArtworkOverride(ArtworkOverrideEntity(it, null, 1, version = 3)) }
        db.trackDao().setLocalArtwork("1", null)

        assertNull("sola no vuelve a abrir los archivos", checked(untagged("1"))["1"])
        check.run(again = true)
        assertEquals(PhoneCover.of("1"), covers()["1"])
        // La foto de otra carpeta sigue sin salir.
        assertNull(checked(untagged("1"), untagged("2", "Music/Fotos/", 9))["2"])
    }

    @Test
    fun `correcting a name does not pin the photo as the cover`() = runTest {
        sync.replace(listOf(untagged("1")))
        val song = library.observeTracks(TrackFilter.All).first().single()
        OverrideTrackEditor(db.trackDao(), Dispatchers.IO).rename(song, "Nombre", "Artista", "")

        assertNull(checked(untagged("1"))["1"])
        // Y si después el archivo trae la suya, se ve.
        pictures.own["1"] = 11
        assertEquals(PhoneCover.of("1"), checked(untagged("1").copy(sizeBytes = 77))["1"])
    }

    @Test
    fun `a cover is almost square and a photo is not`() {
        val square = listOf(600 to 600, 500 to 493, 1000 to 900)
        val photos = listOf(1600 to 1200, 1080 to 1920, 4000 to 3000, 0 to 0)
        square.forEach { (width, height) -> assertTrue("$width×$height", AndroidSongPictures.isSquare(width, height)) }
        photos.forEach { (width, height) -> assertFalse("$width×$height", AndroidSongPictures.isSquare(width, height)) }
    }
}
