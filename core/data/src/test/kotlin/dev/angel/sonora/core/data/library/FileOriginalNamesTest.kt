package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.TrackFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FileOriginalNamesTest : DatabaseTest() {

    private val files = mapOf("1" to FileName("JEALOUS", "", "Download"), "2" to FileName("Misery", "Maroon 5", "Hands"))
    private val names by lazy {
        FileOriginalNames(db.trackDao(), library, { uri -> files[FolderLibraryReader.sourceIdOf(uri)] }, Dispatchers.IO)
    }

    @Test
    fun `the name of the file comes back and stays after a rescan`() = runTest {
        val scanned = listOf(
            entity("1", title = "JEALOUS", artist = "", album = "Download"),
            entity("2", title = "Misery", artist = "Maroon 5"),
            // Renombrada, pero su archivo ya no se puede leer: no se propone nada.
            entity("3", title = "track03"),
        )
        val tracks = seed(*scanned.toTypedArray())
        val editor = OverrideTrackEditor(db.trackDao(), Dispatchers.IO)
        editor.rename(tracks[0], "Jealousy", "Somebody", "Download")
        editor.rename(tracks[2], "Otra", "Alguien", "")

        val renamed = names.renamed().single()
        assertEquals(listOf("Jealousy", "JEALOUS", ""), listOf(renamed.track.title, renamed.title, renamed.artist))

        editor.rename(renamed.track, renamed.title, renamed.artist, renamed.album)
        sync.replace(scanned)
        val restored = library.observeTracks(TrackFilter.All).first().first { it.id == tracks[0].id }
        assertEquals(listOf("JEALOUS", ""), listOf(restored.title, restored.artist))
        assertTrue(names.renamed().isEmpty())
    }
}
