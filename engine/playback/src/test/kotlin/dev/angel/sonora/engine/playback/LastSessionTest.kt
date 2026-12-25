package dev.angel.sonora.engine.playback

import android.content.Context
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.testing.FakeLibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class LastSessionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = ExoPlayer.Builder(context).build()
    private val scope = CoroutineScope(Job())

    @After
    fun release() {
        scope.cancel()
        player.release()
    }

    private fun session() = LastSession(context, FakeLibraryRepository())

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).setUri("file:///nada.mp3").build()

    private fun listenTo(id: String) {
        player.setMediaItem(item(id))
        session().save(player)
        player.clearMediaItems()
    }

    @Test
    fun `turning the service off before the queue is back does not lose where you were`() {
        listenTo("track:1#x")

        session().save(player)

        assertEquals(listOf("track:1#x"), session().read()?.ids)
    }

    @Test
    fun `songs that can not be found for a while do not lose where you were`() = runBlocking {
        listenTo("track:1#x")

        // La tarjeta SD todavía no se lee: la biblioteca no tiene ninguna de las guardadas.
        session().apply {
            restoreInto(player)
            watch(player, scope)
            save(player)
        }

        assertEquals(listOf("track:1#x"), session().read()?.ids)
    }

    @Test
    fun `emptying the queue forgets it`() {
        listenTo("track:1#x")
        player.setMediaItem(item("track:1#x"))
        session().watch(player, scope)

        player.clearMediaItems()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(session().read())
    }

    @Test
    fun `a small queue is saved whole`() {
        val ids = (1..10).map { "track:$it#x" }
        assertEquals(ids to 4, LastSession.window(ids, 4))
    }

    @Test
    fun `a huge queue keeps a window around the current song, mostly ahead`() {
        val ids = (0 until 2_000).map { "track:$it#x" }
        val (kept, index) = LastSession.window(ids, 1_000, max = 100)
        assertEquals(100, kept.size)
        assertEquals("track:1000#x", kept[index])
        assertEquals(20, index)
        val (atStart, first) = LastSession.window(ids, 3, max = 100)
        assertEquals("track:3#x", atStart[first])
    }

    @Test
    fun `songs that no longer exist are skipped and the current one keeps its place`() {
        val (items, index, keeps) = LastSession.remap(listOf("a", null, "c", "d"), 2)
        assertEquals(listOf("a", "c", "d"), items)
        assertEquals(1, index)
        assertTrue(keeps)
    }

    @Test
    fun `if the current song is gone, it continues with the next one from the start`() {
        val (items, index, keeps) = LastSession.remap(listOf("a", "b", null, "d"), 2)
        assertEquals("d", items[index])
        assertFalse(keeps)
        val (_, last, _) = LastSession.remap(listOf("a", "b", null), 2)
        assertEquals(1, last)
    }
}
