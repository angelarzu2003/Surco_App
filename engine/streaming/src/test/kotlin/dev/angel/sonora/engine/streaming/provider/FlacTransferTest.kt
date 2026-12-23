package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.engine.streaming.provider.FlacTransfer.Reply
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlacTransferTest {

    private val song = "fLaC".encodeToByteArray() + ByteArray(300_000) { (it % 251).toByte() }
    private val output = ByteArrayOutputStream()
    private val asked = mutableListOf<Pair<String, Long>>()
    private var closed = 0

    private fun full(bytes: ByteArray = song, length: Long? = song.size.toLong(), body: InputStream = ByteArrayInputStream(bytes)) =
        Reply(200, null, length, { body }) { closed++ }

    private fun rest(offset: Long) = Reply(
        206,
        "bytes $offset-${song.size - 1}/${song.size}",
        song.size - offset,
        { ByteArrayInputStream(song, offset.toInt(), song.size) },
    ) { closed++ }

    /** Da [bytes] bytes y luego se cae la red. */
    private fun cutAfter(bytes: Int) = object : InputStream() {
        private val source = ByteArrayInputStream(song, 0, bytes)
        override fun read(): Int = source.read().also { if (it < 0) throw IOException("connection reset") }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            source.read(b, off, len).also { if (it < 0) throw IOException("connection reset") }
    }

    private suspend fun download(
        expected: Long? = null,
        maxBytes: Long = Long.MAX_VALUE,
        to: OutputStream = output,
        onProgress: suspend (Long) -> Unit = {},
        reply: (attempt: Int, offset: Long) -> Reply,
    ) = FlacTransfer(maxBytes, expected, { url, offset ->
        asked += url to offset
        reply(asked.size, offset)
    }, { "url${asked.size + 1}" }).copyTo("url1", to, onProgress)

    private fun failure(result: Result<*>) = result.exceptionOrNull() as IOException

    @Test
    fun `a whole file is written once`() = runTest {
        assertEquals(song.size.toLong(), download { _, _ -> full() }.bytesWritten)
        assertArrayEquals(song, output.toByteArray())
        assertEquals(1, asked.size)
    }

    @Test
    fun `after a cut it continues where it was with a new address`() = runTest {
        download { attempt, offset -> if (attempt == 1) full(body = cutAfter(100_000)) else rest(offset) }
        assertArrayEquals(song, output.toByteArray())
        assertEquals(listOf("url1" to 0L, "url2" to 100_000L), asked)
        assertEquals(2, closed)
    }

    @Test
    fun `a server that cannot continue does not repeat what was saved`() = runTest {
        download { attempt, _ -> if (attempt == 1) full(body = cutAfter(100_000)) else full() }
        assertArrayEquals(song, output.toByteArray())
    }

    @Test
    fun `a file cut without an error is noticed`() = runTest {
        download { attempt, offset -> if (attempt == 1) full(song.copyOf(200_000)) else rest(offset) }
        assertArrayEquals(song, output.toByteArray())
    }

    @Test
    fun `without a size from the server the one of the page is used`() = runTest {
        val result = runCatching { download(expected = 18_000_000) { _, _ -> full(length = null) } }
        assertEquals("La descarga del FLAC se cortó", failure(result).message)
    }

    @Test
    fun `a web page is never written and it gives up after a few tries`() = runTest {
        val page = "<html>sesja wygasła</html>".repeat(10).encodeToByteArray()
        val result = runCatching { download { _, _ -> full(page, page.size.toLong()) } }
        assertEquals("Lo descargado no es un FLAC válido", failure(result).message)
        assertEquals(0, output.size())
        assertEquals(4, asked.size)
    }

    @Test
    fun `it never mixes two files`() = runTest {
        val other = song.copyOf().also { it[10] = 99 }
        val result = runCatching { download { attempt, _ -> if (attempt == 1) full(body = cutAfter(100_000)) else full(other) } }
        assertEquals("El servidor FLAC dio otro archivo", failure(result).message)
        assertEquals(100_000, output.size())
    }

    @Test
    fun `a file over the limit is not asked again`() = runTest {
        assertTrue(runCatching { download(maxBytes = 1_000) { _, _ -> full() } }.isFailure)
        assertEquals(1, asked.size)
        assertEquals(0, output.size())
    }

    @Test
    fun `a full phone stops the download instead of retrying`() = runTest {
        val disk = object : OutputStream() {
            override fun write(b: Int) = throw IOException("ENOSPC")
        }
        assertEquals("ENOSPC", failure(runCatching { download(to = disk) { _, _ -> full() } }).message)
        val noSpace = runCatching { download(onProgress = { throw IOException("sin espacio") }) { _, _ -> full() } }
        assertEquals("sin espacio", failure(noSpace).message)
        assertEquals(2, asked.size)
    }
}
