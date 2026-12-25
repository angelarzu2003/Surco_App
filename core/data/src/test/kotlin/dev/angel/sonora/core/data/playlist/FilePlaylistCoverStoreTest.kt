package dev.angel.sonora.core.data.playlist

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.PlaylistId
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FilePlaylistCoverStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val covers = File(context.filesDir, "covers")
    private val store = FilePlaylistCoverStore(context, Dispatchers.Unconfined)
    private val list = PlaylistId(7)

    @After
    fun cleanUp() {
        covers.deleteRecursively()
    }

    private fun picture(name: String, width: Int, height: Int): Uri {
        val uri = "content://fotos/$name".toUri()
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { png.inputStream() }
        return uri
    }

    private fun files() = covers.listFiles().orEmpty().map { it.name }

    @Test
    fun `the new cover replaces the old one`() = runTest {
        File(covers.apply { mkdirs() }, "7_1.jpg").writeText("la de antes")
        File(covers, "8_1.jpg").writeText("de otra lista")
        val saved = store.import(list, picture("mar", 60, 40).toString())
        val left = files()
        assertTrue("$left", "7_1.jpg" !in left && "8_1.jpg" in left)
        assertTrue("$saved en $left", left.count { it.startsWith("7_") && saved!!.endsWith(it) } == 1)
    }

    @Test
    fun `if the new one can not be written the old one stays`() = runTest {
        File(covers.apply { mkdirs() }, "7_1.jpg").writeText("la de antes")
        store.compress = { _, output ->
            output.write(1)
            false
        }
        assertNull(store.import(list, picture("mar", 60, 40).toString()))
        assertEquals("ni la nueva a medias ni la lista sin portada", listOf("7_1.jpg"), files())
    }

    @Test
    fun `an app that lends the picture and fails does not close Surco`() = runTest {
        val uri = "content://fotos/rota".toUri()
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { error("la nube no contestó") }
        assertNull(store.import(list, uri.toString()))
    }

    @Test
    fun `a very long and thin picture still works`() = runTest {
        var size = 0 to 0
        store.compress = { bitmap, _ ->
            size = bitmap.width to bitmap.height
            true
        }
        assertNotNull(store.import(list, picture("tira", 1, 3_000).toString()))
        assertTrue("$size", size.first == 1 && size.second <= 1_024)
    }
}
