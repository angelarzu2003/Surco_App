package dev.angel.sonora.core.data.library

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.database.entity.QuickAccessPinEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomBlockedArtistsTest : DatabaseTest() {

    private val blocked by lazy { RoomBlockedArtists(db.quickAccessDao(), Dispatchers.Unconfined) }

    @Test
    fun `a blocked artist is remembered with the same key as always`() = runTest {
        blocked.block("  Joji ")
        assertEquals(setOf("Joji"), blocked.all())
        assertEquals(listOf("hidden:artist:Joji"), db.quickAccessDao().observePins().first().map { it.key })
    }

    /** La tabla viene de versiones anteriores: trae listas y álbumes fijados o quitados que no son artistas bloqueados. */
    @Test
    fun `what older versions pinned or hid is not mistaken for a blocked artist`() = runTest {
        val dao = db.quickAccessDao()
        listOf("artist:Joji", "playlist:3", "hidden:album:12", "hidden:artist:Drake").forEachIndexed { index, key ->
            dao.pin(QuickAccessPinEntity(key, index.toLong()))
        }
        assertEquals(setOf("Drake"), blocked.all())
        blocked.block("Joji")
        assertEquals("lo fijado se suelta al bloquearlo", false, dao.observePins().first().any { it.key == "artist:Joji" })
        assertEquals(setOf("Drake", "Joji"), blocked.all())
    }
}
