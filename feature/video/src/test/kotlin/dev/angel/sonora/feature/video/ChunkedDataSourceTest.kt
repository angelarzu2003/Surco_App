package dev.angel.sonora.feature.video

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import kotlin.math.min
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChunkedDataSourceTest {

    /** Un "servidor" que responde rangos como YouTube: 206 con Content-Range y nunca más de lo pedido. */
    private class FakeServer(private val file: ByteArray) : DataSource {
        val requests = mutableListOf<Pair<Long, Long>>()
        private var data = ByteArray(0)
        private var offset = 0
        private var headers = emptyMap<String, List<String>>()

        override fun open(dataSpec: DataSpec): Long {
            val start = dataSpec.position.toInt()
            val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) file.size else min(file.size, start + dataSpec.length.toInt())
            requests += dataSpec.position to dataSpec.length
            data = file.copyOfRange(start, end)
            offset = 0
            headers = mapOf("Content-Range" to listOf("bytes $start-${end - 1}/${file.size}"))
            return data.size.toLong()
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (this.offset >= data.size) return C.RESULT_END_OF_INPUT
            val n = min(length, data.size - this.offset)
            data.copyInto(buffer, offset, this.offset, this.offset + n)
            this.offset += n
            return n
        }

        override fun getResponseHeaders() = headers
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun getUri(): Uri? = null
        override fun close() = Unit
    }

    private fun readAll(source: DataSource): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(3)
        while (true) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private val file = ByteArray(10) { it.toByte() }

    @Test
    fun `an open-ended read is fetched in chunks and the player gets the whole file and its size`() {
        val server = FakeServer(file)
        val source = ChunkedDataSource(server, chunkBytes = 4)
        assertEquals(10L, source.open(DataSpec(Uri.EMPTY)))
        assertArrayEquals(file, readAll(source))
        // Con el tamaño ya conocido (Content-Range), el último trozo pide justo lo que falta.
        assertEquals(listOf(0L to 4L, 4L to 4L, 8L to 2L), server.requests)
    }

    @Test
    fun `a seek in the middle with a known length asks only for what is missing`() {
        val server = FakeServer(file)
        val source = ChunkedDataSource(server, chunkBytes = 4)
        assertEquals(5L, source.open(DataSpec.Builder().setUri(Uri.EMPTY).setPosition(3).setLength(5).build()))
        assertArrayEquals(file.copyOfRange(3, 8), readAll(source))
        assertEquals(listOf(3L to 4L, 7L to 1L), server.requests)
    }
}
