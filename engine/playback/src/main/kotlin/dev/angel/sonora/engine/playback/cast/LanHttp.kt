package dev.angel.sonora.engine.playback.cast

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URISyntaxException

/**
 * HTTP mínimo para hablar con aparatos de la red local (descripción y control UPnP). Va por un socket propio: la app
 * solo permite HTTPS hacia internet y los aparatos DLNA solo hablan HTTP sin cifrar dentro de tu Wi-Fi.
 *
 * Todo lo que llega de un aparato es entrada no confiable: cualquier dato inválido (dirección mal escrita, tamaño
 * negativo o enorme, demasiadas cabeceras) termina en [IOException], que es lo que el resto del paquete ya maneja. Antes
 * algunos casos lanzaban otras excepciones que nadie atrapaba y la app se cerraba al abrir "Transmitir".
 */
internal object LanHttp {

    class Response(val code: Int, val headers: Map<String, String>, val body: String, val localAddress: InetAddress)

    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        maxBody: Int = MAX_BODY,
        /** Cuánto se espera la respuesta; la conexión siempre tiene [TIMEOUT_MS]. */
        readTimeoutMs: Int = TIMEOUT_MS,
    ): Response {
        val uri = parseUri(url)
        if (uri.scheme != "http") throw IOException("Solo HTTP local")
        val host = uri.host ?: throw IOException("URL sin host")
        val port = if (uri.port > 0) uri.port else DEFAULT_PORT
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), TIMEOUT_MS)
            socket.soTimeout = readTimeoutMs
            val path = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            val head = buildString {
                append("$method $path HTTP/1.1\r\n")
                append("Host: $host:$port\r\n")
                append("Connection: close\r\n")
                append("User-Agent: $USER_AGENT\r\n")
                headers.forEach { (k, v) -> append("$k: $v\r\n") }
                if (body != null) append("Content-Length: ${body.size}\r\n")
                append("\r\n")
            }
            val out = socket.getOutputStream()
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            body?.let(out::write)
            out.flush()
            return parse(socket.getInputStream(), socket.localAddress, maxBody)
        }
    }

    /** [URI] de una dirección que mandó un aparato; una mal formada es [IOException], no [URISyntaxException]. */
    fun parseUri(text: String): URI = try {
        URI(text)
    } catch (e: URISyntaxException) {
        throw IOException("Dirección inválida", e)
    }

    private fun parse(input: InputStream, local: InetAddress, maxBody: Int): Response {
        val status = readLine(input) ?: throw IOException("Sin respuesta")
        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("Respuesta inválida: $status")
        val headers = readHeaders(input)
        val raw = if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            readChunked(input, maxBody)
        } else {
            val length = headers["content-length"]?.toIntOrNull()
            if (length != null) readExactly(input, length, maxBody) else readAll(input, maxBody)
        }
        return Response(code, headers, raw.toString(Charsets.UTF_8), local)
    }

    /** Cabeceras hasta la línea vacía, con el nombre en minúsculas. */
    fun readHeaders(input: InputStream): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        var line = readLine(input)
        while (!line.isNullOrEmpty()) {
            if (headers.size >= MAX_HEADERS) throw IOException("Demasiadas cabeceras")
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            line = readLine(input)
        }
        return headers
    }

    private fun readChunked(input: InputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var size = chunkSize(input)
        while (size > 0) {
            // Sin tope total, muchos trozos chicos sumaban más que MAX_BODY.
            if (out.size().toLong() + size > maxBody) throw IOException("Respuesta demasiado grande")
            out.write(readExactly(input, size, maxBody))
            readLine(input)
            size = chunkSize(input)
        }
        return out.toByteArray()
    }

    private fun chunkSize(input: InputStream): Int = readLine(input)?.substringBefore(';')?.trim()?.toIntOrNull(HEX) ?: 0

    private fun readExactly(input: InputStream, length: Int, maxBody: Int): ByteArray {
        // Content-Length lo manda el aparato: negativo o enorme no es un tamaño válido.
        if (length !in 0..maxBody) throw IOException("Tamaño de respuesta inválido: $length")
        val buffer = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(buffer, read, length - read)
            if (n < 0) break
            read += n
        }
        return if (read == length) buffer else buffer.copyOf(read)
    }

    private fun readAll(input: InputStream, maxBody: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > maxBody) throw IOException("Respuesta demasiado grande")
        }
        return out.toByteArray()
    }

    /** Una línea terminada en CRLF (o LF), en ISO-8859-1 como las cabeceras HTTP; null al final. */
    fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (out.size() == 0) null else out.toString(Charsets.ISO_8859_1.name())
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
            if (out.size() > MAX_LINE) throw IOException("Línea demasiado larga")
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private const val DEFAULT_PORT = 80
    private const val TIMEOUT_MS = 5_000
    private const val HEX = 16
    private const val BUFFER = 8 * 1024
    private const val MAX_LINE = 8 * 1024
    const val MAX_BODY = 1024 * 1024
    private const val MAX_HEADERS = 64
    const val USER_AGENT = "Android/UPnP/1.0 Surco/2.0 DLNADOC/1.50"
}
