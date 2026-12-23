package dev.angel.sonora.engine.playback.cast

import dev.angel.sonora.core.domain.playback.CastDevice
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException
import java.util.Locale

/** Búsqueda SSDP de reproductores DLNA/UPnP (la Xbox con "Play To", Smart TVs, bocinas de red). */
internal object Ssdp {

    /**
     * Direcciones de descripción (LOCATION) de los reproductores que respondieron, sin repetir y como mucho
     * [MAX_DEVICES]. Solo las de confianza ([trustedLocation]): un aparato de la red no puede mandar al teléfono a otro
     * host ni a internet.
     */
    fun discover(timeoutMs: Int = SEARCH_MS): Set<String> {
        val found = LinkedHashSet<String>()
        MulticastSocket().use { socket ->
            socket.soTimeout = RECEIVE_MS
            // UPnP pide TTL 2 o más: con 1 la búsqueda no pasa de un repetidor o una red en malla a la Xbox.
            socket.timeToLive = TTL
            val group = InetAddress.getByName(GROUP)
            repeat(SENDS) {
                TARGETS.forEach { target ->
                    val message = "M-SEARCH * HTTP/1.1\r\nHOST: $GROUP:$PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n" +
                        "USER-AGENT: ${LanHttp.USER_AGENT}\r\n\r\n"
                    val bytes = message.toByteArray(Charsets.US_ASCII)
                    socket.send(DatagramPacket(bytes, bytes.size, group, PORT))
                }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(BUFFER)
            while (System.currentTimeMillis() < deadline && found.size < MAX_DEVICES) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                location(String(packet.data, 0, packet.length, Charsets.ISO_8859_1))
                    ?.takeIf { trustedLocation(it, packet.address) }
                    ?.let(found::add)
            }
        }
        return found
    }

    fun location(response: String): String? = response.lineSequence()
        .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
        ?.substringAfter(':')?.trim()
        ?.takeIf { it.startsWith("http://") }

    /**
     * Una LOCATION que vale la pena pedir: HTTP a una IP literal (sin consulta DNS) privada o de enlace local, nunca
     * loopback, comodín ni multidifusión, y la misma IP que mandó la respuesta. Sin [sender] (la última usada, guardada
     * en preferencias) basta con que sea una IP privada.
     */
    internal fun trustedLocation(location: String, sender: InetAddress?): Boolean {
        val uri = try {
            LanHttp.parseUri(location)
        } catch (_: IOException) {
            return false
        }
        val host = uri.host ?: return false
        if (uri.scheme != "http" || !IPV4.matches(host)) return false
        val address = try {
            InetAddress.getByName(host)
        } catch (_: IOException) {
            return false
        }
        val local = address.isSiteLocalAddress || address.isLinkLocalAddress
        val forbidden = address.isLoopbackAddress || address.isAnyLocalAddress || address.isMulticastAddress
        return local && !forbidden && (sender == null || sender == address)
    }

    private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Más no tiene sentido en una casa, y a cada una se le pide su descripción. */
    const val MAX_DEVICES = 32

    private const val GROUP = "239.255.255.250"
    private const val PORT = 1900
    private const val SENDS = 2
    private const val SEARCH_MS = 3_500
    private const val RECEIVE_MS = 400
    private const val BUFFER = 4096
    private const val TTL = 4
    private val TARGETS = listOf("urn:schemas-upnp-org:device:MediaRenderer:1", "urn:schemas-upnp-org:service:AVTransport:1")
}

/** Un reproductor DLNA ya descrito: su nombre y la dirección de control de AVTransport. */
internal class DlnaRenderer(
    val device: CastDevice,
    /** Dirección de su descripción: se recuerda para encontrarlo al instante la próxima vez. */
    val location: String,
    private val avTransport: String,
    private val serviceType: String,
    private val rendering: Pair<String, String>? = null,
    /** ConnectionManager: qué formatos dice que reproduce (para el registro de diagnóstico). */
    private val connection: Pair<String, String>? = null,
) : CastRenderer {
    /** Deja cambiar el volumen desde el teléfono (RenderingControl). */
    override val hasVolume: Boolean get() = rendering != null

    data class Position(val positionMs: Long, val durationMs: Long)

    /**
     * La Xbox contesta SetAVTransportURI recién cuando abrió el audio: con una canción convertida a WAV pasaba de los
     * 5 s de siempre y se tomaba como rechazo aunque ya la estaba cargando (registro, 17/12). Se le espera más.
     */
    override fun setUri(url: String, metadata: String) {
        soap(
            avTransport,
            serviceType,
            "SetAVTransportURI",
            "<CurrentURI>${xmlEscape(url)}</CurrentURI><CurrentURIMetaData>${xmlEscape(metadata)}</CurrentURIMetaData>",
            readTimeoutMs = SET_URI_TIMEOUT_MS,
        )
    }

    /** La dirección de la canción que el aparato tiene puesta (GetMediaInfo → CurrentURI), sin escapar. */
    override fun currentUri(): String = tag(action("GetMediaInfo"), "CurrentURI")?.let(::xmlUnescape).orEmpty()

    override fun play() {
        action("Play", "<Speed>1</Speed>")
    }

    override fun pause() {
        action("Pause")
    }

    override fun stop() {
        action("Stop")
    }

    override fun seek(positionMs: Long) {
        action("Seek", "<Unit>REL_TIME</Unit><Target>${formatTime(positionMs)}</Target>")
    }

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING o NO_MEDIA_PRESENT. */
    override fun transportState(): String = tag(action("GetTransportInfo"), "CurrentTransportState").orEmpty()

    override fun position(): Position {
        val reply = action("GetPositionInfo")
        return Position(parseTime(tag(reply, "RelTime")), parseTime(tag(reply, "TrackDuration")))
    }

    /** Volumen 0-100 del aparato. */
    override fun volume(): Int? {
        val (url, type) = rendering ?: return null
        return tag(soap(url, type, "GetVolume", "<Channel>Master</Channel>"), "CurrentVolume")?.toIntOrNull()
    }

    override fun setVolume(value: Int) {
        val (url, type) = rendering ?: return
        soap(url, type, "SetVolume", "<Channel>Master</Channel><DesiredVolume>$value</DesiredVolume>")
    }

    /** Los tipos de audio y video que dice reproducir (GetProtocolInfo → Sink); vacío si no lo dice. */
    fun sinkFormats(): List<String> {
        val (url, type) = connection ?: return emptyList()
        val sink = tag(soap(url, type, "GetProtocolInfo", withInstance = false), "Sink")?.let(::xmlUnescape).orEmpty()
        return sink.split(',').mapNotNull { it.split(':').getOrNull(MIME_FIELD)?.trim()?.ifBlank { null } }.distinct()
    }

    /** Los datos de la canción que el aparato dice tener (GetMediaInfo → CurrentURIMetaData), sin escapar. */
    fun currentMetadata(): String = tag(action("GetMediaInfo"), "CurrentURIMetaData")?.let(::xmlUnescape).orEmpty()

    private fun action(name: String, args: String = ""): String = soap(avTransport, serviceType, name, args)

    private fun soap(
        url: String,
        serviceType: String,
        name: String,
        args: String = "",
        withInstance: Boolean = true,
        readTimeoutMs: Int = DEFAULT_SOAP_TIMEOUT_MS,
    ): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$name xmlns:u=\"$serviceType\">${if (withInstance) "<InstanceID>0</InstanceID>" else ""}$args</u:$name>" +
            "</s:Body></s:Envelope>"
        val response = LanHttp.request(
            url,
            method = "POST",
            headers = mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$serviceType#$name\""),
            body = body.toByteArray(Charsets.UTF_8),
            readTimeoutMs = readTimeoutMs,
        )
        if (response.code != HTTP_OK) {
            val detail = tag(response.body, "errorDescription") ?: tag(response.body, "errorCode") ?: "HTTP ${response.code}"
            throw IOException("$name: $detail")
        }
        return response.body
    }

    companion object {
        private const val HTTP_OK = 200
        private const val DEFAULT_SOAP_TIMEOUT_MS = 5_000
        private const val SET_URI_TIMEOUT_MS = 20_000
        private const val TIME_PARTS = 3
        private const val MS_PER_SECOND = 1000L
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L

        /** "http-get:*:audio/wav:*": el tipo es el tercer campo. */
        private const val MIME_FIELD = 2

        /** Descripción del aparato: unas decenas de KB; más no es de un reproductor. */
        private const val MAX_DESCRIPTION = 256 * 1024

        /** Lee la descripción del aparato; null si no es un reproductor con AVTransport. */
        fun describe(location: String): Pair<DlnaRenderer, String>? {
            val response = LanHttp.request(location, maxBody = MAX_DESCRIPTION)
            if (response.code != HTTP_OK) return null
            val xml = response.body
            // Un URLBase hacia otro host se ignora: el aparato no decide a qué otra máquina habla el teléfono.
            val base = tag(xml, "URLBase")?.takeIf { it.startsWith("http") && sameHost(it, location) } ?: location
            val (control, serviceType) = service(xml, base, location, ":AVTransport:") ?: return null
            val name = tag(xml, "friendlyName")?.let(::xmlUnescape)?.ifBlank { null } ?: LanHttp.parseUri(location).host
            val id = tag(xml, "UDN") ?: location
            val device = CastDevice(id = id, name = name, model = tag(xml, "modelName")?.let(::xmlUnescape))
            val rendering = service(xml, base, location, ":RenderingControl:")
            val connection = service(xml, base, location, ":ConnectionManager:")
            val renderer = DlnaRenderer(device, location, control, serviceType, rendering, connection)
            return renderer to response.localAddress.hostAddress.orEmpty()
        }

        /**
         * Dirección de control y tipo del servicio cuyo tipo contiene [kind]. Tiene que ser del mismo aparato que
         * [location] (el puerto puede cambiar): una controlURL hacia otro host se trata como si el servicio no existiera.
         */
        private fun service(xml: String, base: String, location: String, kind: String): Pair<String, String>? {
            val service = blocks(xml, "service").firstOrNull { tag(it, "serviceType")?.contains(kind) == true } ?: return null
            val type = tag(service, "serviceType") ?: return null
            val control = tag(service, "controlURL") ?: return null
            val resolved = try {
                LanHttp.parseUri(base).resolve(control.trim())
            } catch (e: IllegalArgumentException) {
                // resolve() lanza esto con una controlURL mal escrita: para el paquete es una respuesta inválida.
                throw IOException("controlURL inválida", e)
            }
            return resolved.toString().takeIf { sameHost(it, location) }?.let { it to type }
        }

        private fun sameHost(a: String, b: String): Boolean = try {
            val host = LanHttp.parseUri(a).host
            host != null && host.equals(LanHttp.parseUri(b).host, ignoreCase = true)
        } catch (_: IOException) {
            false
        }

        /** Contenido (sin espacios alrededor) del primer `<name>…</name>`, con prefijo de espacio de nombres o no. */
        fun tag(xml: String, name: String): String? = elements(xml, name, limit = 1).firstOrNull()?.trim()

        /** Contenido de cada `<name>…</name>`, en orden. */
        internal fun blocks(xml: String, name: String): List<String> = elements(xml, name, limit = Int.MAX_VALUE)

        /**
         * Lectura tolerante en tiempo lineal. Antes eran expresiones regulares perezosas sobre hasta 1 MB que no viene de
         * nosotros: una respuesta hecha para eso dejaba la búsqueda colgada. Acepta lo mismo de siempre (prefijo opcional
         * como `u:name` y atributos en la apertura) y no exige un XML bien formado, porque los aparatos reales a veces no
         * lo mandan. Busca el siguiente cierre y, hacia atrás sin pasar de lo ya leído, su apertura: cada tramo del texto
         * se recorre una vez.
         */
        private fun elements(xml: String, name: String, limit: Int): List<String> {
            val found = ArrayList<String>()
            var from = 0
            while (found.size < limit) {
                val (closeStart, closeEnd) = closing(xml, name, from) ?: break
                opening(xml, name, from, closeStart)?.let { contentStart -> found += xml.substring(contentStart, closeStart) }
                from = closeEnd
            }
            return found
        }

        /** Inicio y fin del siguiente `</name>` o `</prefijo:name>` (con espacios antes del `>` permitidos). */
        private fun closing(xml: String, name: String, from: Int): Pair<Int, Int>? {
            var at = xml.indexOf("</", from)
            while (at >= 0) {
                val end = nameEnd(xml, at + 2, name)
                if (end != null) {
                    var k = end
                    while (k < xml.length && xml[k].isWhitespace()) k++
                    if (k < xml.length && xml[k] == '>') return at to k + 1
                }
                at = xml.indexOf("</", at + 2)
            }
            return null
        }

        /** Dónde empieza el contenido de la última apertura `<name` (seguida de `>` o espacio) entre [from] y [before]. */
        private fun opening(xml: String, name: String, from: Int, before: Int): Int? {
            var at = if (before > 0) xml.lastIndexOf('<', before - 1) else -1
            while (at >= from) {
                val end = nameEnd(xml, at + 1, name)
                if (end != null && end < before && endsName(xml[end])) {
                    val close = xml.indexOf('>', end)
                    if (close in end until before) return close + 1
                }
                at = if (at == 0) -1 else xml.lastIndexOf('<', at - 1)
            }
            return null
        }

        /** Si en [at] dice `name` o `prefijo:name` (prefijo de letras, números, `_` o `-`), dónde termina; si no, null. */
        private fun nameEnd(xml: String, at: Int, name: String): Int? {
            if (xml.startsWith(name, at) && !isNameChar(xml.getOrNull(at + name.length))) return at + name.length
            var k = at
            while (k < xml.length && isNameChar(xml[k])) k++
            if (k == at || xml.getOrNull(k) != ':') return null
            val start = k + 1
            return if (xml.startsWith(name, start) && !isNameChar(xml.getOrNull(start + name.length))) start + name.length else null
        }

        /** Tras el nombre de una apertura viene `>` o un espacio (y luego atributos). */
        private fun endsName(c: Char): Boolean = c == '>' || c.isWhitespace()

        private fun isNameChar(c: Char?): Boolean = c != null && (c.isLetterOrDigit() || c == '_' || c == '-')

        fun xmlEscape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

        fun xmlUnescape(text: String): String = text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            .replace("&apos;", "'").replace("&amp;", "&")

        /** "H:MM:SS" (o "H:MM:SS.mmm"); 0 si el aparato no lo sabe ("NOT_IMPLEMENTED"). */
        fun parseTime(text: String?): Long {
            val parts = text?.split(':') ?: return 0
            if (parts.size != TIME_PARTS) return 0
            val hours = parts[0].toLongOrNull() ?: return 0
            val minutes = parts[1].toLongOrNull() ?: return 0
            val seconds = parts[2].toDoubleOrNull() ?: return 0
            return ((hours * MINUTES_PER_HOUR + minutes) * SECONDS_PER_MINUTE) * MS_PER_SECOND + (seconds * MS_PER_SECOND).toLong()
        }

        fun formatTime(ms: Long): String {
            val total = (ms / MS_PER_SECOND).coerceAtLeast(0)
            val hours = total / (SECONDS_PER_MINUTE * MINUTES_PER_HOUR)
            val minutes = total / SECONDS_PER_MINUTE % MINUTES_PER_HOUR
            val seconds = total % SECONDS_PER_MINUTE
            // Siempre con números 0-9: en árabe o persa el teléfono usaría los suyos y el aparato no los entiende.
            return "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
        }

        /** Datos de la canción para la pantalla del aparato (DIDL-Lite). */
        fun didl(
            url: String,
            mime: String,
            title: String,
            artist: String,
            album: String?,
            artworkUrl: String?,
            durationMs: Long? = null,
            video: Boolean = false,
            /** La portada más grande (JPEG_SM, hasta 640 px) para las pantallas que la muestran en grande. */
            largeArtworkUrl: String? = null,
        ): String {
            // DLNA pide la miniatura (JPEG_TN, hasta 160 px) primero; la grande va después para quien la use.
            val art = listOf(artworkUrl to "JPEG_TN", largeArtworkUrl to "JPEG_SM")
                .mapNotNull { (url, profile) -> url?.takeIf { it.startsWith("http") }?.let { profile to it } }
                .joinToString("") { (profile, url) -> "<upnp:albumArtURI dlna:profileID=\"$profile\">${xmlEscape(url)}</upnp:albumArtURI>" }
            val albumTag = album?.let { "<upnp:album>${xmlEscape(it)}</upnp:album>" }.orEmpty()
            val duration = durationMs?.takeIf { it > 0 }?.let { " duration=\"${formatTime(it)}.000\"" }.orEmpty()
            return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\" xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\">" +
                "<item id=\"1\" parentID=\"0\" restricted=\"1\">" +
                "<dc:title>${xmlEscape(title)}</dc:title><dc:creator>${xmlEscape(artist)}</dc:creator>" +
                "<upnp:artist>${xmlEscape(artist)}</upnp:artist>$albumTag$art" +
                "<upnp:class>${if (video) "object.item.videoItem" else "object.item.audioItem.musicTrack"}</upnp:class>" +
                "<res protocolInfo=\"http-get:*:$mime:${if (video) CastServer.LIVE_FEATURES else CastServer.DLNA_FEATURES}\"$duration>" +
                "${xmlEscape(url)}</res>" +
                "</item></DIDL-Lite>"
        }
    }
}
