package dev.angel.sonora.core.data.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.FolderVolume
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.testing.FakeSettingsRepository
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaStoreLibraryScannerTest : DatabaseTest() {

    private val root = "content://docs/tree/primary%3AMusic"

    private class Tree(var documents: () -> List<AudioDocument>) : MusicTree {
        override fun hasAccess(tree: String) = true
        override fun grant(tree: String) = Unit
        override fun release(tree: String) = Unit
        override fun describe(tree: String) = "Música" to FolderVolume.INTERNAL
        override fun audioDocuments(tree: String) = documents()
    }

    private object NoArt : EmbeddedArtwork {
        override fun save(key: String, bytes: ByteArray): String? = null
        override fun prune(keep: Set<String>) = Unit
    }

    /** La lectura de etiquetas falla como falla Android en algunos teléfonos: con un error que nadie espera. */
    private var tagsFail = false

    private val tags = object : AudioTagReader {
        override fun read(document: AudioDocument): AudioTags =
            if (tagsFail) throw UnsupportedOperationException("no se puede") else AudioTags(durationMs = 200_000)
    }

    private fun TestScope.scanner(tree: MusicTree) = MediaStoreLibraryScanner(
        context = ApplicationProvider.getApplicationContext<Context>(),
        sync = sync,
        covers = PhoneCoverCheck(db, db.trackDao(), AndroidSongPictures(ApplicationProvider.getApplicationContext()), Dispatchers.IO),
        cards = MemoryCards(ApplicationProvider.getApplicationContext()),
        folderReader = FolderLibraryReader(tree, tags, NoArt, LibraryConfig(), Dispatchers.IO),
        musicTree = tree,
        downloads = db.streamingDao(),
        settings = FakeSettingsRepository().apply { current.value = AppSettings(musicFolders = setOf(root)) },
        config = LibraryConfig(),
        appScope = backgroundScope,
        io = Dispatchers.IO,
    )

    private fun song(name: String) = AudioDocument("$root/document/primary%3AMusic%2F$name", name, "audio/mpeg", 1_000, 5_000, "Music/")

    @Test
    fun `a folder that cannot be read now keeps its songs with their likes and lists`() = runTest {
        val tree = Tree { listOf(song("a.mp3"), song("b.mp3")) }
        val scanner = scanner(tree)
        scanner.scan()
        val songs = library.observeTracks(TrackFilter.All).first()
        assertEquals(2, songs.size)
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, songs.map { it.id }, allowDuplicates = false)

        // Se sacó la tarjeta.
        tree.documents = { throw IllegalArgumentException("La carpeta no se puede leer") }
        scanner.scan()

        assertTrue(scanner.musicFolders.value.single().accessLost)
        assertEquals(songs.map { it.id }.toSet(), library.observeTracks(TrackFilter.All).first().map { it.id }.toSet())
        assertEquals(2, playlists.getEntries(playlist).size)

        // Al volver a ponerla son las mismas.
        tree.documents = { listOf(song("a.mp3"), song("b.mp3")) }
        scanner.scan()
        assertEquals(songs.map { it.id }.toSet(), library.observeTracks(TrackFilter.All).first().map { it.id }.toSet())
    }

    @Test
    fun `leaving the screen while a folder is read does not cut the reading short`() = runTest {
        val reading = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val tree = Tree {
            reading.countDown()
            goOn.await(WAIT_S, TimeUnit.SECONDS)
            listOf(song("a.mp3"))
        }
        val scanner = scanner(tree)
        val screen = launch { scanner.addFolder(root) }
        withContext(Dispatchers.IO) { reading.await(WAIT_S, TimeUnit.SECONDS) }
        screen.cancelAndJoin()
        assertEquals(ScanState.Scanning, scanner.state.value)
        goOn.countDown()

        // La lectura va en otro hilo: se espera con el reloj de verdad.
        withContext(Dispatchers.Default) { withTimeout(WAIT_S.seconds) { scanner.state.first { it is ScanState.Done } } }
        assertEquals(1, library.observeTracks(TrackFilter.All).first().size)
    }

    @Test
    fun `an unexpected error while reading is shown and does not close the app`() = runTest {
        val scanner = scanner(Tree { listOf(song("a.mp3")) })
        tagsFail = true
        scanner.scan()
        assertTrue(scanner.state.value is ScanState.Failed)
        assertNull(scanner.scanProgress.value)

        tagsFail = false
        scanner.scan()
        assertTrue(scanner.state.value is ScanState.Done)
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
