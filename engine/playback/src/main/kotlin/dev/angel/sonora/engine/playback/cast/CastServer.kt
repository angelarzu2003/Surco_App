package dev.angel.sonora.engine.playback.cast

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servidor HTTP del teléfono para el aparato que reproduce: le entrega la canción (local, descargada o en línea) leyéndola
 * con el mismo lector del reproductor, con saltos (Range) para adelantar. Cada sesión tiene una ruta secreta: otros
 * aparatos de la red no pueden pedir nada.
 */
@OptIn(UnstableApi::class)
internal class CastServer(private val newSource: () -> DataSource) {

    /** Una canción publicada: su formato y cómo leerla desde una posición. */
    class Entry(val mime: String, val spec: (Long) -> DataSpec)

    private val token = ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val entries = ConcurrentHashMap<String, Entry>()
    private val counter = AtomicInteger()
    private var server: ServerSocket? = null
    private var pool: ExecutorService? = null

    val port: Int get() = server?.localPort ?: 0

    @Synchronized
    fun start() {
        if (server != null) return
        val socket = ServerSocket(0)
        val workers = Executors.newCachedThreadPool()
        server = socket
        pool = workers
        workers.execute {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                workers.execute { serve(client) }
            }
        }
    }

    @Synchronized
    fun stop() {
        try {
            server?.close()
        } catch (_: IOException) {
            // Ya estaba cerrado.
        }
        server = null
        pool?.shutdownNow()
        pool = null
        entries.clear()
    }

    /** Publica una canción y devuelve su dirección para el aparato; se conservan solo las últimas. */
    fun publish(host: String, entry: Entry, extension: String): String {
        val id = counter.incrementAndGet()
        entries["$id"] = entry
        entries.remove("${id - KEEP}")
        return "http://$host:$port/$token/$id.$extension"
    }

    private fun serve(client: Socket) {
        client.use { socket ->
            try {
                socket.soTimeout = READ_TIMEOUT_MS
                val input = socket.getInputStream()
                val request = LanHttp.readLine(input) ?: return
                val headers = LanHttp.readHeaders(input)
                val parts = request.split(' ')
                val method = parts.getOrNull(0).orEmpty()
                val path = parts.getOrNull(1).orEmpty().trimStart('/').split('/')
                val entry = entryFor(path)
                val out = socket.getOutputStream()
                when {
                    entry == null -> status(out, NOT_FOUND, "Not Found")
                    method != "GET" && method != "HEAD" -> status(out, BAD_METHOD, "Method Not Allowed")
                    else -> stream(out, entry, method == "HEAD", headers["range"])
                }
            } catch (e: IOException) {
                // El aparato cortó la conexión (adelantó, cambió de canción): es normal.
                if (e !is SocketException) Log.w(TAG, "Transmisión cortada: ${e.message}")
            }
        }
    }

    /** Solo bajo la ruta secreta de esta sesión: `/<token>/<n>.ext`. */
    private fun entryFor(path: List<String>): Entry? {
        if (path.size != 2 || path[0] != token) return null
        return entries[path[1].substringBefore('.')]
    }

    private fun stream(out: OutputStream, entry: Entry, headOnly: Boolean, range: String?) {
        val (start, end) = parseRange(range)
        val source = newSource()
        try {
            val opened = source.open(entry.spec(start))
            val total = if (opened == C.LENGTH_UNSET.toLong()) null else start + opened
            if (total != null && start >= total && total > 0) {
                status(out, RANGE_NOT_SATISFIABLE, "Range Not Satisfiable", "Content-Range: bytes */$total\r\n")
                return
            }
            val last = total?.let { minOf(end ?: (it - 1), it - 1) }
            val length = last?.let { it - start + 1 }
            val head = buildString {
                if (range != null && total != null) {
                    append("HTTP/1.1 206 Partial Content\r\n")
                    append("Content-Range: bytes $start-$last/$total\r\n")
                } else {
                    append("HTTP/1.1 200 OK\r\n")
                }
                append("Content-Type: ${entry.mime}\r\n")
                length?.let { append("Content-Length: $it\r\n") }
                if (total != null) append("Accept-Ranges: bytes\r\n")
                append("transferMode.dlna.org: Streaming\r\n")
                append("contentFeatures.dlna.org: $DLNA_FEATURES\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            if (!headOnly) copy(source, out, length)
            out.flush()
        } finally {
            try {
                source.close()
            } catch (_: IOException) {
                // Nada más que cerrar.
            }
        }
    }

    private fun copy(source: DataSource, out: OutputStream, length: Long?) {
        val buffer = ByteArray(BUFFER)
        var remaining = length ?: Long.MAX_VALUE
        while (remaining > 0) {
            val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read == C.RESULT_END_OF_INPUT) break
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun status(out: OutputStream, code: Int, text: String, extra: String = "") {
        out.write("HTTP/1.1 $code $text\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    companion object {
        private const val TAG = "CastServer"
        private const val TOKEN_BYTES = 12
        private const val KEEP = 4
        private const val BUFFER = 64 * 1024
        private const val READ_TIMEOUT_MS = 15_000
        private const val NOT_FOUND = 404
        private const val BAD_METHOD = 405
        private const val RANGE_NOT_SATISFIABLE = 416

        /** Se puede adelantar por bytes y se transmite mientras se reproduce. */
        const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

        /** "bytes=100-" o "bytes=100-199" → (100, null) o (100, 199); sin Range, desde el inicio. */
        fun parseRange(range: String?): Pair<Long, Long?> {
            val match = range?.let { Regex("bytes=(\\d*)-(\\d*)").find(it) } ?: return 0L to null
            val start = match.groupValues[1].toLongOrNull() ?: 0L
            return start to match.groupValues[2].toLongOrNull()
        }
    }
}
