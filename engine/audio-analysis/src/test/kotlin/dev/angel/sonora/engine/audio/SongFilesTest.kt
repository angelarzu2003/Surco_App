package dev.angel.sonora.engine.audio

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@RunWith(AndroidJUnit4::class)
class SongFilesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val song by lazy { folder.newFile("cancion.mp3").apply { writeText("el audio de siempre") } }
    private val backup by lazy { File(folder.root, "copia") }

    private fun <T> edit(block: () -> T): T = editWithBackup(backup, song::inputStream, song::outputStream, block)

    @Test
    fun `a good edit stays and leaves no copy behind`() {
        assertEquals("listo", edit { song.writeText("etiquetas y el audio de siempre").let { "listo" } })
        assertEquals("etiquetas y el audio de siempre", song.readText())
        assertFalse(backup.exists())
    }

    @Test
    fun `when writing fails halfway the song is put back as it was`() {
        val error = assertThrows(IOException::class.java) {
            edit {
                song.writeText("etiq")
                throw IOException("sin espacio")
            }
        }
        assertEquals("sin espacio", error.message)
        assertEquals("el audio de siempre", song.readText())
        assertFalse(backup.exists())
    }

    @Test
    fun `a song that was not touched is not written again`() {
        var writes = 0
        assertThrows(IOException::class.java) {
            editWithBackup(
                backup,
                song::inputStream,
                {
                    writes++
                    song.outputStream()
                },
            ) { throw IOException("formato desconocido") }
        }
        assertEquals(0, writes)
        assertFalse(backup.exists())
    }

    @Test
    fun `if the song cannot be put back, its copy is kept`() {
        assertThrows(IOException::class.java) {
            editWithBackup(backup, song::inputStream, { throw IOException("tarjeta fuera") }) {
                song.writeText("")
                throw IOException("sin espacio")
            }
        }
        assertEquals("el audio de siempre", backup.readText())
    }

    /** Lo que hace el proveedor de Android con la tarjeta fuera, y sin permiso. */
    class Broken : ContentProvider() {
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = when (uri.lastPathSegment) {
            "fuera" -> throw IllegalArgumentException("Failed to determine if is child")
            "sin-permiso" -> throw SecurityException("sin permiso")
            else -> null
        }

        override fun onCreate() = true
        override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
    }

    @Test
    fun `a song that cannot be opened is a read error, and without permission it still says so`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.setupContentProvider(Broken::class.java, "canciones")
        fun open(name: String) = context.openSong("content://canciones/$name".toUri(), "r")

        assertTrue(assertThrows(IOException::class.java) { open("fuera") }.cause is IllegalArgumentException)
        assertThrows(IOException::class.java) { open("nada") }
        assertThrows(SecurityException::class.java) { open("sin-permiso") }
    }
}
