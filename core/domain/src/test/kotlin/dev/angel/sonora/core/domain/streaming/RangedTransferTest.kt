package dev.angel.sonora.core.domain.streaming

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RangedTransferTest {

    private val file = Random(7).nextBytes(10_500)
    private val output = ByteArrayOutputStream()
    private val requests = mutableListOf<Long>()

    private fun transfer(expected: Long? = null, canResume: (IOException) -> Boolean = { true }) =
        RangedTransfer(chunkBytes = CHUNK, expectedBytes = expected, canResume = canResume, pauseMs = 0)

    /** Un servidor con rangos como el de YouTube; [limit] recorta lo que manda en cada respuesta. */
    private fun server(limit: (start: Long) -> Int = { Int.MAX_VALUE }, declaresTotal: Boolean = true) = { start: Long, end: Long ->
        requests += start
        if (start >= file.size) {
            RangedReply(RANGE_NOT_SATISFIABLE, "bytes */${file.size}", null, ByteArrayInputStream(ByteArray(0)))
        } else {
            val last = minOf(end, file.size - 1L)
            val body = file.copyOfRange(start.toInt(), (minOf(last - start + 1, limit(start).toLong()) + start).toInt())
            val range = if (declaresTotal) "bytes $start-$last/${file.size}" else null
            RangedReply(PARTIAL, range, null, ByteArrayInputStream(body))
        }
    }

    @Test
    fun `a full file arrives in chunks`() = runTest {
        assertEquals(file.size.toLong(), transfer().copyTo(output, server()))
        assertArrayEquals(file, output.toByteArray())
        assertEquals(listOf(0L, 4_000L, 8_000L), requests)
    }

    @Test
    fun `a short chunk is not the end while the server says more is left`() = runTest {
        transfer().copyTo(output, server(limit = { start -> if (start == 0L) 1_000 else Int.MAX_VALUE }))
        assertArrayEquals(file, output.toByteArray())
        assertEquals("sigue desde lo recibido", 1_000L, requests[1])
    }

    @Test
    fun `the size announced by the source does not cut the file short`() = runTest {
        // El anuncio dice 5 000, pero el servidor dice 10 500: manda el servidor.
        transfer(expected = 5_000).copyTo(output, server())
        assertArrayEquals(file, output.toByteArray())
    }

    @Test
    fun `the real size is reported once`() = runTest {
        val totals = mutableListOf<Long>()
        transfer().copyTo(output, server(), onTotal = { totals += it })
        assertEquals(listOf(file.size.toLong()), totals)
    }

    @Test
    fun `a network failure repeats only what is missing`() = runTest {
        var failed = false
        val flaky = { start: Long, end: Long ->
            val reply = server()(start, end)
            if (start == 4_000L && !failed) {
                failed = true
                RangedReply(PARTIAL, reply.contentRange, null, FailsAfter(reply.body, 1_500))
            } else {
                reply
            }
        }
        transfer().copyTo(output, flaky)
        assertArrayEquals(file, output.toByteArray())
        assertEquals("continúa tras los 1 500 bytes que sí llegaron", listOf(0L, 4_000L, 5_500L, 9_500L), requests)
    }

    @Test
    fun `a server that keeps failing without progress gives up`() = runTest {
        var attempts = 0
        val broken: suspend (Long, Long) -> RangedReply = { _, _ ->
            attempts++
            throw IOException("sin red")
        }
        val error = runCatching { transfer().copyTo(output, broken) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(3, attempts)
    }

    @Test
    fun `a failure that cannot be repeated stops at once`() = runTest {
        var attempts = 0
        val broken: suspend (Long, Long) -> RangedReply = { _, _ ->
            attempts++
            throw IOException("sin espacio")
        }
        runCatching { transfer(canResume = { false }).copyTo(output, broken) }
        assertEquals(1, attempts)
    }

    @Test
    fun `a server that ignores the range midway does not append the file again`() = runTest {
        val ignoresRange = { start: Long, end: Long ->
            if (start == 0L) server()(start, end) else RangedReply(OK, null, file.size.toLong(), ByteArrayInputStream(file))
        }
        val error = runCatching { transfer().copyTo(output, ignoresRange) }.exceptionOrNull()
        assertTrue(error is IncompleteTransferException)
        assertEquals(CHUNK, output.size().toLong())
    }

    @Test
    fun `another part of the file is rejected before writing it`() = runTest {
        val wrongPart = { start: Long, _: Long ->
            RangedReply(PARTIAL, "bytes ${start + 10}-${start + 20}/${file.size}", null, ByteArrayInputStream(ByteArray(11)))
        }
        val error = runCatching { transfer().copyTo(output, wrongPart) }.exceptionOrNull()
        assertTrue(error is IncompleteTransferException)
        assertEquals(0, output.size())
    }

    @Test
    fun `more bytes than the server declared is an error`() = runTest {
        val oversized = { start: Long, _: Long ->
            RangedReply(PARTIAL, "bytes $start-${start + 9}/10", null, ByteArrayInputStream(ByteArray(20)))
        }
        val error = runCatching { transfer().copyTo(output, oversized) }.exceptionOrNull()
        assertTrue(error is IncompleteTransferException)
    }

    @Test
    fun `without ranges the whole file comes in one reply`() = runTest {
        val plain = { _: Long, _: Long -> RangedReply(OK, null, file.size.toLong(), ByteArrayInputStream(file)) }
        assertEquals(file.size.toLong(), transfer().copyTo(output, plain))
        assertArrayEquals(file, output.toByteArray())
        assertEquals(1, output.size() / file.size)
    }

    @Test
    fun `an exact multiple of the chunk ends with the server's 416`() = runTest {
        val exact = file.copyOf(8_000)
        val noTotal = { start: Long, end: Long ->
            if (start >= exact.size) {
                RangedReply(RANGE_NOT_SATISFIABLE, null, null, ByteArrayInputStream(ByteArray(0)))
            } else {
                RangedReply(PARTIAL, null, null, ByteArrayInputStream(exact.copyOfRange(start.toInt(), minOf(end + 1, 8_000L).toInt())))
            }
        }
        assertEquals(8_000L, transfer().copyTo(output, noTotal))
    }

    @Test
    fun `with no size from the server the announced one catches a cut file`() = runTest {
        val shortChunks = server(limit = { 1_000 }, declaresTotal = false)
        val error = runCatching { transfer(expected = file.size.toLong()).copyTo(output, shortChunks) }.exceptionOrNull()
        assertTrue(error is IncompleteTransferException)
    }

    @Test
    fun `an approximate announced size does not reject a complete file`() = runTest {
        val small = { _: Long, _: Long -> RangedReply(PARTIAL, null, null, ByteArrayInputStream(ByteArray(950))) }
        assertEquals(950L, transfer(expected = 1_000).copyTo(output, small))
    }

    @Test
    fun `an empty file fails`() {
        val empty = { _: Long, _: Long -> RangedReply(OK, null, 0, ByteArrayInputStream(ByteArray(0))) }
        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { transfer().copyTo(output, empty) } }
    }

    @Test
    fun `a broken destination is not resumed`() = runTest {
        var writes = 0
        val full = object : OutputStream() {
            override fun write(b: Int) = throw IOException("disco lleno")
            override fun write(b: ByteArray, off: Int, len: Int) {
                writes++
                throw IOException("disco lleno")
            }
        }
        runCatching { transfer().copyTo(full, server()) }
        assertEquals(1, writes)
    }

    @Test
    fun `content range is parsed`() {
        assertEquals(ContentRange(0, 52_428_800), parseContentRange("bytes 0-4194303/52428800"))
        assertEquals(ContentRange(5, null), parseContentRange("bytes 5-9/*"))
        assertEquals(null, parseContentRange("bytes */100"))
    }

    /** Se corta como una conexión que cae a la mitad. */
    private class FailsAfter(private val source: InputStream, private var left: Int) : InputStream() {
        override fun read(): Int {
            if (left-- <= 0) throw IOException("conexión perdida")
            return source.read()
        }
    }

    private companion object {
        const val CHUNK = 4_000L
        const val OK = 200
        const val PARTIAL = 206
        const val RANGE_NOT_SATISFIABLE = 416
    }
}
