package dev.angel.sonora.engine.playback.cast

import dev.angel.sonora.core.domain.playback.CastDevice
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket
import java.net.SocketTimeoutException

/** Búsqueda SSDP de reproductores DLNA/UPnP (la Xbox con "Play To", Smart TVs, bocinas de red). */
internal object Ssdp {

    /** Direcciones de descripción (LOCATION) de los reproductores que respondieron, sin repetir. */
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
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                location(String(packet.data, 0, packet.length, Charsets.ISO_8859_1))?.let(found::add)
            }
        }
        return found
    }

    fun location(response: String): String? = response.lineSequence()
        .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
        ?.substringAfter(':')?.trim()
        ?.takeIf { it.startsWith("http://") }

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
) {
    /** Deja cambiar el volumen desde el teléfono (RenderingControl). */
    val hasVolume: Boolean get() = rendering != null

    data class Position(val positionMs: Long, val durationMs: Long)

    fun setUri(url: String, metadata: String) = action(
        "SetAVTransportURI",
        "<CurrentURI>${xmlEscape(url)}</CurrentURI><CurrentURIMetaData>${xmlEscape(metadata)}</CurrentURIMetaData>",
    )

    fun play() = action("Play", "<Speed>1</Speed>")

    fun pause() = action("Pause")

    fun stop() = action("Stop")

    fun seek(positionMs: Long) = action("Seek", "<Unit>REL_TIME</Unit><Target>${formatTime(positionMs)}</Target>")

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING o NO_MEDIA_PRESENT. */
    fun transportState(): String = tag(action("GetTransportInfo"), "CurrentTransportState").orEmpty()

    fun position(): Position {
        val reply = action("GetPositionInfo")
        return Position(parseTime(tag(reply, "RelTime")), parseTime(tag(reply, "TrackDuration")))
    }

    /** Volumen 0-100 del aparato. */
    fun volume(): Int? {
        val (url, type) = rendering ?: return null
        return tag(soap(url, type, "GetVolume", "<Channel>Master</Channel>"), "CurrentVolume")?.toIntOrNull()
    }

    fun setVolume(value: Int) {
        val (url, type) = rendering ?: return
        soap(url, type, "SetVolume", "<Channel>Master</Channel><DesiredVolume>$value</DesiredVolume>")
    }

    private fun action(name: String, args: String = ""): String = soap(avTransport, serviceType, name, args)

    private fun soap(url: String, serviceType: String, name: String, args: String = ""): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
            "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<u:$name xmlns:u=\"$serviceType\"><InstanceID>0</InstanceID>$args</u:$name>" +
            "</s:Body></s:Envelope>"
        val response = LanHttp.request(
            url,
            method = "POST",
            headers = mapOf("Content-Type" to "text/xml; charset=\"utf-8\"", "SOAPACTION" to "\"$serviceType#$name\""),
            body = body.toByteArray(Charsets.UTF_8),
        )
        if (response.code != HTTP_OK) {
            val detail = tag(response.body, "errorDescription") ?: tag(response.body, "errorCode") ?: "HTTP ${response.code}"
            throw IOException("$name: $detail")
        }
        return response.body
    }

    companion object {
        private const val HTTP_OK = 200
        private const val TIME_PARTS = 3
        private const val MS_PER_SECOND = 1000L
        private const val SECONDS_PER_MINUTE = 60L
        private const val MINUTES_PER_HOUR = 60L

        /** Lee la descripción del aparato; null si no es un reproductor con AVTransport. */
        fun describe(location: String): Pair<DlnaRenderer, String>? {
            val response = LanHttp.request(location)
            if (response.code != HTTP_OK) return null
            val xml = response.body
            val base = tag(xml, "URLBase")?.takeIf { it.startsWith("http") } ?: location
            val (control, serviceType) = service(xml, base, ":AVTransport:") ?: return null
            val name = tag(xml, "friendlyName")?.let(::xmlUnescape)?.ifBlank { null } ?: LanHttp.parseUri(location).host
            val id = tag(xml, "UDN") ?: location
            val device = CastDevice(id = id, name = name, model = tag(xml, "modelName")?.let(::xmlUnescape))
            val renderer = DlnaRenderer(device, location, control, serviceType, service(xml, base, ":RenderingControl:"))
            return renderer to response.localAddress.hostAddress.orEmpty()
        }

        /** Dirección de control y tipo del servicio cuyo tipo contiene [kind]. */
        private fun service(xml: String, base: String, kind: String): Pair<String, String>? {
            val service = blocks(xml, "service").firstOrNull { tag(it, "serviceType")?.contains(kind) == true } ?: return null
            val type = tag(service, "serviceType") ?: return null
            val control = tag(service, "controlURL") ?: return null
            val resolved = try {
                LanHttp.parseUri(base).resolve(control.trim())
            } catch (e: IllegalArgumentException) {
                // resolve() lanza esto con una controlURL mal escrita: para el paquete es una respuesta inválida.
                throw IOException("controlURL inválida", e)
            }
            return resolved.toString() to type
        }

        fun tag(xml: String, name: String): String? =
            Regex("<(?:[\\w-]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[\\w-]+:)?$name>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)?.groupValues?.get(1)?.trim()

        private fun blocks(xml: String, name: String): List<String> =
            Regex("<(?:[\\w-]+:)?$name(?:\\s[^>]*)?>(.*?)</(?:[\\w-]+:)?$name>", RegexOption.DOT_MATCHES_ALL)
                .findAll(xml).map { it.groupValues[1] }.toList()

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
            return "%d:%02d:%02d".format(hours, minutes, seconds)
        }

        /** Datos de la canción para la pantalla del aparato (DIDL-Lite). */
        fun didl(url: String, mime: String, title: String, artist: String, album: String?, artworkUrl: String?): String {
            val art = artworkUrl?.takeIf { it.startsWith("http") }
                ?.let { "<upnp:albumArtURI>${xmlEscape(it)}</upnp:albumArtURI>" }
                .orEmpty()
            val albumTag = album?.let { "<upnp:album>${xmlEscape(it)}</upnp:album>" }.orEmpty()
            return "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" " +
                "xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">" +
                "<item id=\"1\" parentID=\"0\" restricted=\"1\">" +
                "<dc:title>${xmlEscape(title)}</dc:title><dc:creator>${xmlEscape(artist)}</dc:creator>" +
                "<upnp:artist>${xmlEscape(artist)}</upnp:artist>$albumTag$art" +
                "<upnp:class>object.item.audioItem.musicTrack</upnp:class>" +
                "<res protocolInfo=\"http-get:*:$mime:${CastServer.DLNA_FEATURES}\">${xmlEscape(url)}</res>" +
                "</item></DIDL-Lite>"
        }
    }
}
