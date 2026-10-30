package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.TrackFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OverrideTrackEditorTest : DatabaseTest() {

    @Test
    fun `a name written by hand stays after a rescan and keeps the artwork`() = runTest {
        val scanned = listOf(entity("1", title = "track01", artist = "", album = "").copy(artworkUri = "content://albumart/1"))
        val (track) = seed(*scanned.toTypedArray())
        OverrideTrackEditor(db.trackDao(), Dispatchers.IO).rename(track, " Yo Estoy Japi ", "Desconocido", "Memes")
        sync.replace(scanned)
        val edited = library.observeTracks(TrackFilter.All).first().single()
        assertEquals(listOf("Yo Estoy Japi", "Desconocido", "Memes"), listOf(edited.title, edited.artist, edited.album))
        assertEquals("content://albumart/1", edited.artworkUri)
        assertEquals(true, db.trackDao().artworkOverride("1")?.userEdited)
    }
}
