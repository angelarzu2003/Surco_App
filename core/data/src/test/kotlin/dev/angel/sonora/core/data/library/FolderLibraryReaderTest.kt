package dev.angel.sonora.core.data.library

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.FolderVolume
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@RunWith(AndroidJUnit4::class)
class FolderLibraryReaderTest {

    private val root = "content://docs/tree/primary%3AMusic"

    private fun doc(name: String, size: Long = 1_000, modified: Long = 5_000, folder: String? = "Music/") =
        AudioDocument("$root/document/primary%3AMusic%2F$name", name, "audio/mpeg", size, modified, folder)

    private class Tree(var documents: Map<String, List<AudioDocument>>, var access: Boolean = true) : MusicTree {
        override fun hasAccess(tree: String) = access
        override fun grant(tree: String) = Unit
        override fun release(tree: String) = Unit
        override fun describe(tree: String) = "Música" to FolderVolume.INTERNAL
        override fun audioDocuments(tree: String) = documents[tree].orEmpty()
    }

    private class Tags(val byName: Map<String, AudioTags> = emptyMap()) : AudioTagReader {
        val read = ConcurrentHashMap.newKeySet<String>()
        override fun read(document: AudioDocument): AudioTags {
            read += document.name
            return byName[document.name] ?: AudioTags(durationMs = 200_000)
        }
    }

    private class Art : EmbeddedArtwork {
        val saved = ConcurrentHashMap<String, Int>()
        var kept: Set<String>? = null
        override fun save(key: String, bytes: ByteArray): String {
            saved.merge(key, 1, Int::plus)
            return "file:///art/$key.jpg"
        }
        override fun prune(keep: Set<String>) {
            kept = keep
        }
    }

    private val art = Art()

    private fun reader(tree: MusicTree, tags: AudioTagReader) = FolderLibraryReader(tree, tags, art, LibraryConfig(), Dispatchers.Default)

    @Test
    fun `tags give the song its data and album art is shared per album`() = runTest {
        val tags = Tags(
            mapOf(
                "a.mp3" to AudioTags("Uno", "Faros", "Disco", "Faros", 200_000, 3, 2020, "Rock", artwork = byteArrayOf(1)),
                "b.mp3" to AudioTags("Dos", "Faros", "Disco", "Faros", 180_000, artwork = byteArrayOf(1)),
            ),
        )
        val scan = reader(Tree(mapOf(root to listOf(doc("a.mp3"), doc("b.mp3")))), tags).read(setOf(root), emptyMap())

        val one = scan.tracks.single { it.title == "Uno" }
        assertEquals("Faros", one.artist)
        assertEquals(3, one.trackNumber)
        assertEquals("Music/", one.folder)
        assertEquals("local", one.source)
        // El final del URI, igual que el id de MediaStore: lo que usan editar datos y las copias.
        assertEquals(one.uri.substringAfterLast('/'), one.sourceId)
        assertEquals(one.albumId, scan.tracks.single { it.title == "Dos" }.albumId)
        assertEquals(one.artworkUri, scan.tracks.single { it.title == "Dos" }.artworkUri)
        assertEquals(setOf("Faros|Disco"), art.saved.keys)
        assertEquals(2, scan.folders.single().trackCount)
    }

    @Test
    fun `files without tags are named after the file`() = runTest {
        val files = listOf(doc("Soda Stereo - Persiana.mp3"), doc("suelta_uno.mp3"))
        val scan = reader(Tree(mapOf(root to files)), Tags()).read(setOf(root), emptyMap())

        val named = scan.tracks.single { it.title == "Persiana" }
        assertEquals("Soda Stereo", named.artist)
        assertEquals("", scan.tracks.single { it.title == "suelta uno" }.artist)
    }

    @Test
    fun `files that did not change are not read again`() = runTest {
        val tree = Tree(mapOf(root to listOf(doc("a.mp3"), doc("b.mp3"))))
        val first = reader(tree, Tags()).read(setOf(root), emptyMap())
        val known = first.tracks.associateBy { it.sourceId }

        tree.documents = mapOf(root to listOf(doc("a.mp3"), doc("b.mp3", size = 2_000), doc("c.mp3")))
        val tags = Tags()
        val progress = ArrayList<Pair<Int, Int>>()
        val second = reader(tree, tags).read(setOf(root), known) { done, total -> synchronized(progress) { progress += done to total } }

        assertEquals(setOf("b.mp3", "c.mp3"), tags.read.toSet())
        assertEquals(3, second.tracks.size)
        assertEquals(2, progress.maxOf { it.second })
    }

    @Test
    fun `an ALAC is told apart from an AAC, also if it was read before`() = runTest {
        val file = doc("a.m4a", size = 50_000_000)
        val tags = Tags(mapOf("a.m4a" to AudioTags(durationMs = 200_000, mimeType = "audio/mp4", sampleRateHz = 96_000, bitDepth = 24)))
        val read = reader(Tree(mapOf(root to listOf(file))), tags).read(setOf(root), emptyMap()).tracks.single()
        assertEquals("audio/alac", read.mimeType)

        val before = mapOf(read.sourceId to read.copy(mimeType = "audio/mp4"))
        val nothingToRead = Tags()
        val again = reader(Tree(mapOf(root to listOf(file))), nothingToRead).read(setOf(root), before).tracks.single()
        assertEquals("audio/alac", again.mimeType)
        assertTrue("sin volver a abrir el archivo", nothingToRead.read.isEmpty())
    }

    @Test
    fun `very short audio stays out like the rest of the library`() = runTest {
        val tags = Tags(mapOf("tono.mp3" to AudioTags(durationMs = 2_000)))
        val scan = reader(Tree(mapOf(root to listOf(doc("tono.mp3")))), tags).read(setOf(root), emptyMap())
        assertTrue(scan.tracks.isEmpty())
    }

    @Test
    fun `a folder that lost its access is reported and keeps its artwork`() = runTest {
        val scan = reader(Tree(emptyMap(), access = false), Tags()).read(setOf(root), emptyMap())

        assertEquals(setOf(root), scan.lost)
        assertTrue(scan.folders.single().accessLost)
        assertEquals(null, art.kept)
    }

    @Test
    fun `a folder revoked while listing counts as lost instead of failing the scan`() = runTest {
        val tree = object : MusicTree by Tree(emptyMap()) {
            override fun audioDocuments(tree: String): List<AudioDocument> = throw SecurityException("sin permiso")
        }
        val scan = reader(tree, Tags()).read(setOf(root), emptyMap())
        assertEquals(setOf(root), scan.lost)
    }

    /** Lo que contesta Android cuando se sacó la tarjeta o se borró la carpeta: null, ni siquiera una lista vacía. */
    class GoneFolder : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    @Test
    fun `a folder on a card that was taken out is lost, not empty`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.setupContentProvider(GoneFolder::class.java, "com.android.externalstorage.documents")
        val card = "content://com.android.externalstorage.documents/tree/1A2B-3C4D%3AMusic"
        context.contentResolver.takePersistableUriPermission(card.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val scan = reader(SafMusicTree(context), Tags()).read(setOf(card), emptyMap())

        // Perdida: LocalTrackSync conserva sus canciones. Vacía, las borraba con sus "Me gusta" y su lugar en las listas.
        assertEquals(setOf(card), scan.lost)
        assertEquals(FolderVolume.SD_CARD, scan.folders.single().volume)
    }

    @Test
    fun `album art that does not fit in the phone leaves the song without it instead of stopping the scan`() {
        val picture = ByteArrayOutputStream().also {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        // Un archivo donde iba la carpeta: no se puede escribir, igual que con el almacenamiento lleno.
        val notAFolder = File.createTempFile("art", "").apply { deleteOnExit() }
        assertEquals(null, FileEmbeddedArtwork(notAFolder).save("Faros|Disco", picture.toByteArray()))
    }

    @Test
    fun `only artwork still in use survives a complete scan`() = runTest {
        val tags = Tags(mapOf("a.mp3" to AudioTags(durationMs = 200_000, album = "Disco", artwork = byteArrayOf(1))))
        reader(Tree(mapOf(root to listOf(doc("a.mp3")))), tags).read(setOf(root), emptyMap())
        assertEquals(setOf("file:///art/|Disco.jpg"), art.kept)
    }

    @Test
    fun `document ids become paths like the ones from the phone`() {
        assertEquals("Music/Rock/", FolderLibraryReader.folderOf("primary:Music/Rock/a.mp3"))
        assertEquals(null, FolderLibraryReader.folderOf("primary:a.mp3"))
        assertEquals(null, FolderLibraryReader.folderOf("opaque-id"))
    }

    @Test
    fun `audio is recognized by type or extension`() {
        assertTrue(FolderLibraryReader.isAudio("x", "audio/flac"))
        assertTrue(FolderLibraryReader.isAudio("x.OPUS", "application/octet-stream"))
        assertFalse(FolderLibraryReader.isAudio("cover.jpg", "image/jpeg"))
        assertFalse(FolderLibraryReader.isAudio("notas", null))
    }

    @Test
    fun `reduced artwork files are shared and pruned`() {
        val dir = File.createTempFile("art", "").let {
            it.delete()
            it.mkdirs()
            it
        }
        val store = FileEmbeddedArtwork(dir)
        File(dir, "vieja.jpg").writeBytes(byteArrayOf(1))
        store.prune(emptySet())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        dir.deleteRecursively()
    }
}
