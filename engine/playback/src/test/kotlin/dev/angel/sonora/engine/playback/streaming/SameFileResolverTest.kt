package dev.angel.sonora.engine.playback.streaming

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SameFileResolverTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val song = DataSpec(Uri.parse("sonora://youtube/x"))
    private var now: Uri = Uri.EMPTY
    private val resolver = SameFileResolver { it.withUri(now) }

    private fun file(name: String, content: String): Uri = Uri.fromFile(folder.root.resolve(name).apply { writeText(content) })

    private fun openFrom(uri: Uri): Uri {
        now = uri
        return resolver.resolveDataSpec(song).uri
    }

    @Test
    fun `the same file is opened as many times as needed`() {
        val file = file("a.m4a", "aac")
        assertEquals(file, openFrom(file))
        assertEquals(file, openFrom(file))
    }

    @Test
    fun `it does not go on halfway through another file`() {
        openFrom(file("a.m4a", "aac"))
        assertThrows(SongFileChanged::class.java) { openFrom(file("a.webm", "opus")) }
    }

    @Test
    fun `the same name with other content is another file too`() {
        openFrom(file("a.webm", "opus 65"))
        assertThrows(SongFileChanged::class.java) { openFrom(file("a.webm", "opus 130, más grande")) }
    }

    @Test
    fun `an online song that finished downloading is read from the start of its file`() {
        openFrom(Uri.parse("https://a.example/1"))
        assertThrows(SongFileChanged::class.java) { openFrom(file("a.webm", "opus")) }
    }

    @Test
    fun `the address of an online song can change halfway`() {
        openFrom(Uri.parse("https://a.example/1"))
        val renewed = Uri.parse("https://b.example/2")
        assertEquals(renewed, openFrom(renewed))
    }
}
