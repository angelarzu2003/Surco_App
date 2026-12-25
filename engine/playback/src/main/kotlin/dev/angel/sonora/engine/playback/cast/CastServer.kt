package dev.angel.sonora.engine.playback.cast

import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Servidor HTTP del teléfono para el aparato que reproduce: le entrega la canción (local, descargada o en línea) leyéndola
 * con el mismo lector del reproductor, con saltos (Range) para adelantar. Cada sesión tiene una ruta secreta: otros
 * aparatos de la red no pueden pedir nada.
 *
 * Solo escucha en la dirección del Wi-Fi con la que se llegó al aparato (no en datos móviles ni en una VPN) y atiende
 * como mucho [MAX_CLIENTS] conexiones a la vez: un aparato real usa una o dos, y sin tope cualquiera de la red podía
 * abrir cientos y ocupar un hilo por cada una.
 */
@OptIn(UnstableApi::class)
internal class CastServer(
    /** Páginas para el navegador (ver [WebCastSite]); null para un aparato DLNA. */
    private val web: WebRoutes? = null,
    private val newSource: () -> DataSource,
) {

    /** Lo que no es una canción publicada: la página para el navegador y lo que esta pregunta. */
    interface WebRoutes {
        /** [path] sin la consulta; null si no existe (404). */
        fun handle(path: String, query: Map<String, String>): WebPage?
    }

    class WebPage(val type: String, val body: ByteArray)

    /**
     * Una canción publicada: su formato y cómo leerla desde una posición. Con [converted], lo que se entrega es esa
     * conversión a WAV (aparatos que no abren AAC ni Opus, como la Xbox) y [spec] es de dónde se baja la original.
     */
    class Entry(
        val mime: String,
        val converted: WavTranscode? = null,
        /** Un video que se arma al vuelo desde un momento (ms); sin tamaño, se adelanta por tiempo. */
        val live: ((Long, OutputStream) -> Unit)? = null,
        /** Una portada (JPEG_TN o JPEG_SM): se entrega como imagen DLNA ("Interactive"), no como audio. */
        val imageProfile: String? = null,
        val spec: (Long) -> DataSpec,
    )

    private val token = ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private val entries = ConcurrentHashMap<String, Entry>()
    private val counter = AtomicInteger()
    private var server: ServerSocket? = null
    private var acceptor: Thread? = null
    private var workers: ThreadPoolExecutor? = null

    val port: Int get() = server?.localPort ?: 0

    /** La dirección en la que escucha (para las pruebas); null si no está arrancado. */
    internal val boundAddress: InetAddress? get() = server?.inetAddress

    /**
     * Escucha solo en [bind]: la IP del teléfono en la red donde está el aparato. Con [preferredPort] (el navegador: que la
     * dirección sea siempre la misma) se usa ese si está libre; si no, cualquiera.
     */
    @Synchronized
    fun start(bind: InetAddress, preferredPort: Int = 0) {
        if (server != null) return
        val socket = try {
            ServerSocket(preferredPort, BACKLOG, bind)
        } catch (e: java.net.BindException) {
            if (preferredPort == 0) throw e
            ServerSocket(0, BACKLOG, bind)
        }
        // Sin cola: si ya hay MAX_CLIENTS atendiéndose, la conexión nueva se rechaza (se cierra) en vez de esperar.
        val pool = ThreadPoolExecutor(0, MAX_CLIENTS, IDLE_SECONDS, TimeUnit.SECONDS, SynchronousQueue())
        server = socket
        workers = pool
        acceptor = Thread({ accept(socket, pool) }, "CastServer-accept").apply {
            isDaemon = true
            start()
        }
    }

    private fun accept(socket: ServerSocket, pool: ThreadPoolExecutor) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            try {
                pool.execute { serve(client) }
            } catch (_: RejectedExecutionException) {
                closeQuietly(client)
            }
        }
    }

    /** Funciona aunque [start] haya fallado: primero se deja de aceptar, luego se cortan las que estaban en curso. */
    @Synchronized
    fun stop() {
        server?.let(::closeQuietly)
        server = null
        acceptor = null
        workers?.shutdownNow()
        workers = null
        entries.clear()
    }

    private fun closeQuietly(closeable: java.io.Closeable) {
        try {
            closeable.close()
        } catch (_: IOException) {
            // Ya estaba cerrado.
        }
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
                val target = parts.getOrNull(1).orEmpty()
                val entry = entryFor(target.substringBefore('?').trimStart('/').split('/'))
                val out = socket.getOutputStream()
                if (entry != null) {
                    respond(out, method, entry, headers)
                } else if (method != "GET" || !servePage(out, target)) {
                    status(out, NOT_FOUND, "Not Found")
                }
            } catch (e: IOException) {
                // El aparato cortó la conexión (adelantó, cambió de canción): es normal.
                if (e !is SocketException) Log.w(TAG, "Transmisión cortada: ${e.message}")
            } catch (
                // Una conexión rara nunca debe cerrar la app: este hilo es del servidor, no de la pantalla.
                @Suppress("TooGenericExceptionCaught") e: RuntimeException,
            ) {
                Log.w(TAG, "Transmisión con error: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun respond(out: OutputStream, method: String, entry: Entry, headers: Map<String, String>) {
        val range = headers["range"]?.takeIf(::understood)
        when {
            method != "GET" && method != "HEAD" -> status(out, BAD_METHOD, "Method Not Allowed")
            entry.converted != null -> streamConverted(out, entry.mime, entry.converted, method == "HEAD", range)
            entry.live != null -> streamLive(out, entry.mime, entry.live, method == "HEAD", headers[TIME_SEEK])
            else -> stream(out, entry, method == "HEAD", range)
        }
    }

    /** Una página del navegador ([web]); false si no hay o no existe. */
    private fun servePage(out: OutputStream, target: String): Boolean {
        val page = web?.handle(target.substringBefore('?'), WebJson.query(target.substringAfter('?', ""))) ?: return false
        val head = "HTTP/1.1 200 OK\r\nContent-Type: ${page.type}\r\nContent-Length: ${page.body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(page.body)
        out.flush()
        return true
    }

    /** Solo bajo la ruta secreta de esta sesión: `/<token>/<n>.ext`. */
    private fun entryFor(path: List<String>): Entry? {
        // En tiempo constante, como UpdateIntentToken: la comparación no da pistas de cuántas letras se acertaron.
        if (path.size != 2 || !MessageDigest.isEqual(path[0].toByteArray(), token.toByteArray())) return null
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
                append(dlnaHeaders(entry.imageProfile))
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

    /**
     * Cómo se entrega: el audio como "Streaming"; una portada ([imageProfile]) como imagen "Interactive", que es como la
     * pide DLNA (un aparato estricto, Windows o la Xbox, no acepta una portada "Streaming").
     */
    private fun dlnaHeaders(imageProfile: String?): String = if (imageProfile != null) {
        "transferMode.dlna.org: Interactive\r\ncontentFeatures.dlna.org: DLNA.ORG_PN=$imageProfile;$IMAGE_FEATURES\r\n"
    } else {
        "transferMode.dlna.org: Streaming\r\ncontentFeatures.dlna.org: $DLNA_FEATURES\r\n"
    }

    /** La conversión a WAV: su tamaño final se conoce al empezar, así que admite Range desde el principio. */
    private fun streamConverted(out: OutputStream, mime: String, wav: WavTranscode, headOnly: Boolean, range: String?) {
        val total = wav.awaitTotal()
        val (start, end) = parseRange(range)
        if (start >= total) {
            status(out, RANGE_NOT_SATISFIABLE, "Range Not Satisfiable", "Content-Range: bytes */$total\r\n")
            return
        }
        val last = minOf(end ?: (total - 1), total - 1)
        val length = last - start + 1
        val head = buildString {
            if (range != null) {
                append("HTTP/1.1 206 Partial Content\r\n")
                append("Content-Range: bytes $start-$last/$total\r\n")
            } else {
                append("HTTP/1.1 200 OK\r\n")
            }
            append("Content-Type: $mime\r\n")
            append("Content-Length: $length\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: $DLNA_FEATURES\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) wav.copyTo(out, start, length)
        out.flush()
    }

    /**
     * Un video armado al vuelo (MPEG-TS): no tiene tamaño, así que no admite Range; si el aparato pide un momento
     * (TimeSeekRange.dlna.org: npt=…) se arma desde ahí.
     */
    private fun streamLive(out: OutputStream, mime: String, live: (Long, OutputStream) -> Unit, headOnly: Boolean, timeSeek: String?) {
        val startMs = parseNpt(timeSeek)
        val head = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mime\r\n")
            if (timeSeek != null) append("TimeSeekRange.dlna.org: npt=${startMs / MS_PER_SECOND}-\r\n")
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: $LIVE_FEATURES\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        if (!headOnly) live(startMs, out)
        out.flush()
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

        /** Entradas que se guardan: la canción que suena, la siguiente y sus portadas, con margen. */
        private const val KEEP = 8
        private const val BUFFER = 64 * 1024
        private const val READ_TIMEOUT_MS = 15_000
        private const val BACKLOG = 16
        private const val IDLE_SECONDS = 30L

        /** Conexiones atendidas a la vez. */
        const val MAX_CLIENTS = 8
        private const val NOT_FOUND = 404
        private const val BAD_METHOD = 405
        private const val RANGE_NOT_SATISFIABLE = 416

        /** Se puede adelantar por bytes y se transmite mientras se reproduce. */
        const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

        /** Una imagen que se pide entera (sin adelantar), en primer plano. */
        const val IMAGE_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=00F00000000000000000000000000000"

        /** Se adelanta por tiempo (no por bytes) y se convierte en el teléfono. */
        const val LIVE_FEATURES = "DLNA.ORG_OP=10;DLNA.ORG_CI=1;DLNA.ORG_FLAGS=01100000000000000000000000000000"
        private const val TIME_SEEK = "timeseekrange.dlna.org"
        private const val MS_PER_SECOND = 1_000L

        /** "npt=12.5-" o "npt=00:01:02.5-" → milisegundos; sin cabecera, 0. */
        fun parseNpt(header: String?): Long {
            val value = header?.substringAfter("npt=", "")?.substringBefore('-')?.trim().orEmpty()
            if (value.isEmpty()) return 0
            val parts = value.split(':')
            val seconds = parts.fold(0.0) { total, part -> total * SECONDS_PER_MINUTE + (part.toDoubleOrNull() ?: 0.0) }
            return (seconds * MS_PER_SECOND).toLong()
        }

        private const val SECONDS_PER_MINUTE = 60

        private val RANGE = Regex("bytes=(\\d+)-(\\d*)")

        /**
         * Un pedido con inicio. "bytes=-500" (los últimos 500) se contestaba con los primeros: el que no se entiende se
         * ignora y va el archivo entero, como permite HTTP.
         */
        fun understood(range: String): Boolean = RANGE.containsMatchIn(range)

        /** "bytes=100-" o "bytes=100-199" → (100, null) o (100, 199); sin Range, desde el inicio. */
        fun parseRange(range: String?): Pair<Long, Long?> {
            val match = range?.let(RANGE::find) ?: return 0L to null
            val start = match.groupValues[1].toLongOrNull() ?: 0L
            return start to match.groupValues[2].toLongOrNull()
        }
    }
}
