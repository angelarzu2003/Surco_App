package dev.angel.sonora.core.data.library

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.OpenableColumns
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

@RunWith(AndroidJUnit4::class)
class ContentPhoneFilesTest {

    private val phone = Robolectric.setupContentProvider(Phone::class.java, "media")
    private val files = ContentPhoneFiles(ApplicationProvider.getApplicationContext<Context>())
    private val song = testTrack(7).copy(sizeBytes = 5_000)

    @Test
    fun `it deletes the file of the song`() {
        assertEquals(PhoneDeletion.DONE, files.delete(song))
        assertEquals(listOf(song.uri), phone.deleted)
    }

    @Test
    fun `if the number now belongs to another file it does not touch it`() {
        phone.size = 4_999
        assertEquals(PhoneDeletion.CHANGED, files.delete(song))
        phone.size = null
        assertEquals("ya no existe", PhoneDeletion.CHANGED, files.delete(song))
        assertEquals(emptyList<String>(), phone.deleted)
    }

    @Test
    fun `when Android wants to ask first, or nobody knows what it weighed, the user decides`() {
        assertEquals(PhoneDeletion.ASKS, files.delete(song.copy(sizeBytes = null)))
        phone.asks = true
        assertEquals(PhoneDeletion.ASKS, files.delete(song))
        assertEquals(emptyList<String>(), phone.deleted)
    }

    class Phone : ContentProvider() {
        var size: Long? = 5_000
        var asks = false
        val deleted = mutableListOf<String>()

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

        override fun query(uri: Uri, columns: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): Cursor =
            MatrixCursor(arrayOf(OpenableColumns.SIZE)).apply { size?.let { addRow(arrayOf(it)) } }

        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int {
            if (asks) throw SecurityException("lo decide el usuario")
            deleted += uri.toString()
            return 1
        }
    }
}
