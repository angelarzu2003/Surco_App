package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton

interface FlacMusicFinder {
    fun search(query: String, page: Int = 1, popular: Boolean = false): List<RemoteTrack>
    fun resolve(song: RemoteTrack): FlacMusicFinderProvider.Resolved
    fun isFinderTrack(sourceId: String): Boolean
}

/**
 * Fuente de archivos .flac: flacmusicfinder.top (buscador) + hostuje.net (host real).
 *
 * Flujo completo, invertido a mano y reproducible con peticiones HTTP simples:
 *  1. Reto anti-bot: la página protegida pinta `var cid=<N>`; pidiendo `/load.gif?id=<N>` el
 *     servidor responde `Set-Cookie: <hash>=OK` y con esa cookie el contenido se sirve sin JS.
 *  2. `GET /index.html?s=<query>` (o `/m/<pagina>/<query_con_guiones_bajos>.html?sortby=1`) devuelve
 *     filas `h1.post-title` con el nombre del archivo y su tamaño (16 por página).
 *  3. `GET /s/<hash>/<nombre>.html` expone el botón `//flacmusicfinder.top/d/?id=<token opaco>`.
 *  4. `GET /d/?id=<token>` redirige 302 -> flacmusicfinder.com/f1/?h=<md5>&id=... -> 301 ->
 *     flacmusicfinder.top/f1/... -> 302 -> `https://hostuje.net/file.php?id=<fileId>`.
 *  5. La página de hostuje trae el form de descarga (REG, OK, hasz, id, name, mime, k, filea),
 *     un script de "preload" (`<hex>.php`) cuya petición registra la intención de descarga en la
 *     sesión, y los metadatos FLAC reales (artista, título, Hz, canales, bits, álbum, año...).
 *  6. `POST file.php?id=<fileId>` con esos campos -> 302 -> `https://<nodo>.hostuje.info/f-<ts>.html
 *     ?id=...&sid=...`, que SIRVE el .flac (Content-Disposition: attachment). La URL es de UN SOLO
 *     USO: pedirla dos veces devuelve 302, por eso cada intento de [downloadTo] pide una nueva.
 *
 * Sin el paso de preload el POST responde "Twoja sesja wygasła" (sesión expirada).
 */
@Singleton
class FlacMusicFinderProvider @Inject constructor() : FlacMusicFinder {

    private val http = Http()

    /** Resultado de resolver una canción hasta el archivo final. */
    data class Resolved(val directUrl: String, val fileName: String, val sizeBytes: Long, val meta: FlacMeta?)

    /** Archivo descargado con su duración real leída del STREAMINFO. */
    data class Downloaded(val file: File, val info: FlacInfo?, val durationMs: Long)

    data class StreamedDownload(val bytesWritten: Long, val info: FlacInfo?)

    /** Busca por palabras y las ordena con [rank]. La web pagina de 16 en 16. */
    override fun search(query: String, page: Int, popular: Boolean): List<RemoteTrack> = if (page > 1 || popular) {
        rank(query, tracksIn(http.getFlacMusic(searchUrl(query, page, popular))))
    } else {
        findTracks(query, http::getFlacMusic)
    }

    /** Resuelve una canción hasta la URL directa (de un solo uso) del .flac en el nodo de hostuje. */
    override fun resolve(song: RemoteTrack): Resolved = try {
        resolveOnce(song)
    } catch (e: FileNotFoundException) {
        // La página ya no existe: pedirla otra vez no la devuelve.
        throw e
    } catch (_: IOException) {
        // Son varias peticiones seguidas y basta con que se caiga una: se intenta otra vez desde el principio.
        resolveOnce(song)
    }

    private fun resolveOnce(song: RemoteTrack): Resolved {
        // 3) página de la canción -> token de descarga
        val page = parseTrackPage(http.getFlacMusic(song.sourceId), song.sourceId)

        // 4) cadena de redirecciones -> id del archivo en hostuje
        val fileId = hostujeFileId(http.followRedirects(page.downloadUrl))

        // 5) página de hostuje -> form + script de preload + metadatos
        val hostujeHtml = http.getHostuje("https://hostuje.net/file.php?id=$fileId")
        val form = parseHostujeForm(hostujeHtml)

        // registra la intención de descarga en la sesión (sin esto el POST responde "sesión expirada"):
        // 1º el script <hex>.php, 2º la ruta de imagen que ese script llama
        val preloadJs = http.get("https://hostuje.net/${form.preloadScriptSrc}")
        http.getHostuje("https://hostuje.net/" + parsePreloadUrl(preloadJs))

        // 6) POST -> 302 con la URL del nodo que sirve el archivo (un solo uso)
        val gate = http.postForm("https://hostuje.net/file.php?id=$fileId", form.fields)
        return Resolved(
            directUrl = gate,
            fileName = page.fileName,
            sizeBytes = form.sizeBytes,
            meta = parseFlacMeta(hostujeHtml),
        )
    }

    /** Descarga el .flac verificado (magic `fLaC`) y devuelve el archivo con su duración real. */
    fun download(song: RemoteTrack, target: File): Downloaded = downloadUrl(resolve(song).directUrl, target)

    /** [download] sin resolver: para cuando ya se tiene la URL directa. */
    fun downloadUrl(directUrl: String, target: File): Downloaded {
        val info = http.streamToFile(directUrl, target)
        return Downloaded(target, info, info?.let { durationMs(it.totalSamples, it.sampleRateHz) } ?: 0L)
    }

    /**
     * Baja [song] a [output] empezando por [directUrl]. Si se corta, pide otra dirección de la misma canción y sigue donde
     * iba ([FlacTransfer]).
     */
    suspend fun downloadTo(
        song: RemoteTrack,
        directUrl: String,
        expectedBytes: Long?,
        output: OutputStream,
        maxBytes: Long,
        onProgress: suspend (Long) -> Unit,
    ): StreamedDownload = FlacTransfer(maxBytes, expectedBytes, http::openFile, renew = { renewedUrl(song) })
        .copyTo(directUrl, output, onProgress)

    /** La primera dirección la revisa la cadena (UrlPolicy); las que se piden a media descarga, aquí. */
    private fun renewedUrl(song: RemoteTrack): String =
        resolve(song).directUrl.takeIf(::isFileNode) ?: throw IOException("El sitio FLAC dio una dirección no permitida")

    override fun isFinderTrack(sourceId: String): Boolean = isTrackPage(sourceId)

    companion object {
        const val BASE = "https://flacmusicfinder.top"
        val CID: Regex = Regex("""var\s+cid\s*=\s*(\d+)""")
        private const val STREAMINFO_BYTES = 64
        private const val PAGE_SIZE = 16
        private const val HEX = 16
        private val FILE_DOMAINS = listOf("hostuje.net", "hostuje.info", "hostuje.org")

        // ---------------------------------------------------------------- URLs

        /** `/index.html?s=a+b` para la página 1; `/m/<pagina>/<query_con_guiones>.html` para el resto. */
        fun searchUrl(query: String, page: Int = 1, popular: Boolean = false): String {
            val path = if (page <= 1) {
                "/index.html?s=" + URLEncoder.encode(query, "UTF-8")
            } else {
                "/m/$page/" + URLEncoder.encode(query.trim().replace(Regex("\\s+"), "_"), "UTF-8") + ".html"
            }
            return BASE + path + if (popular) "?sortby=1" else ""
        }

        /**
         * La primera página y, solo si ninguna fila tiene todas las palabras, la misma búsqueda sin acentos (los archivos
         * suelen venir sin ellos) y la segunda página: con un artista de muchas canciones, la buena no cabía en la primera.
         * [fetch] pide una dirección; si falla en una de las extra, vale lo que ya se encontró.
         */
        internal fun findTracks(query: String, fetch: (String) -> String): List<RemoteTrack> {
            val asked = words(query)
            val first = fetch(searchUrl(query))
            val hits = tracksIn(first).toMutableList()
            val plain = withoutAccents(query)
            val extra = listOfNotNull(
                searchUrl(plain).takeIf { plain != Normalizer.normalize(query, Normalizer.Form.NFC) },
                searchUrl(query, page = 2).takeIf { parseSearch(first).size >= PAGE_SIZE },
            )
            for (url in extra) {
                if (hits.any { words(it.title).containsAll(asked) }) break
                hits += try {
                    tracksIn(fetch(url))
                } catch (_: IOException) {
                    emptyList()
                }
            }
            return rank(query, hits)
        }

        /** Solo las filas que de verdad son un FLAC: lo demás no se puede bajar y le quitaba el lugar a otra. */
        private fun tracksIn(html: String): List<TrackHit> = parseSearch(html).filter { isTrackPage(it.pageUrl) }

        /** Los servidores de donde se baja el archivo; siempre por HTTPS. */
        internal fun isFileNode(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            val host = uri.host.orEmpty()
            return uri.scheme == "https" && FILE_DOMAINS.any { host == it || host.endsWith(".$it") }
        }

        private fun isTrackPage(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme == "https" && uri.host == "flacmusicfinder.top" &&
                uri.path.startsWith("/s/") && uri.path.endsWith(".flac.html", ignoreCase = true)
        }

        // ------------------------------------------------------- parsers puros

        /**
         * Filas de búsqueda: cada bloque `post-item` trae `h1.post-title > a` (nombre del archivo)
         * y una etiqueta de tamaño tipo `18 MB`. Las filas sin enlace se descartan.
         */
        fun parseSearch(html: String): List<TrackHit> = html.split("""<div class="post-item">""")
            .drop(1)
            .mapNotNull { block ->
                val link = Regex("""<h1 class="post-title">\s*<a href="([^"]+)">(.*?)</a>""").find(block)
                    ?: return@mapNotNull null
                val title = htmlDecode(link.groupValues[2].replace(Regex("<[^>]+>"), ""))
                val size = Regex("""glyphicon-time"></span>\s*([\d.]+\s*(?:MB|KB))""").find(block)
                TrackHit(title, htmlDecode(link.groupValues[1]), parseSize(size?.groupValues?.get(1)))
            }

        /** Página de canción: botón `Download (26 MB)` con el token opaco `/d/?id=...`. */
        fun parseTrackPage(html: String, pageUrl: String): TrackPage {
            val anchor = Regex("""href="((?:https?:)?//[^"]*/d/\?id=[^"]+)""").find(html)
                ?: throw IOException("la página de flacmusicfinder no trae enlace /d/ (¿reto anti-bot sin resolver?)")
            val size = Regex("""Download \(([\d.]+\s*(?:MB|KB))\)""").find(html)
            val downloadUrl = htmlDecode(anchor.groupValues[1]).let { if (it.startsWith("//")) "https:$it" else it }
            val downloadUri = runCatching { URI(downloadUrl) }.getOrNull()
            if (downloadUri?.scheme != "https" || downloadUri.host !in setOf("flacmusicfinder.top", "flacmusicfinder.com")) {
                throw IOException("la página devolvió un enlace de descarga no permitido")
            }
            return TrackPage(
                fileName = htmlDecode(URLDecoder.decode(pageUrl.substringAfterLast('/').removeSuffix(".html"), "UTF-8")),
                pageUrl = pageUrl,
                sizeBytes = parseSize(size?.groupValues?.get(1)),
                downloadUrl = downloadUrl,
            )
        }

        /** Form de hostuje: campos ocultos en los dos órdenes que usa (name-then-value y value-then-name). */
        fun parseHostujeForm(html: String): HostujeForm {
            val form = Regex(
                """<form method="post" action="file\.php\?id=([a-f0-9]{32})"[^>]*>(.*?)</form>""",
                RegexOption.DOT_MATCHES_ALL,
            ).find(html) ?: throw IOException("hostuje no devuelve el form de descarga")
            val fields = linkedMapOf<String, String>()
            Regex("""<input type="hidden"[^>]*name="([^"]+)"[^>]*value="([^"]*)"""")
                .findAll(form.groupValues[2]).forEach { fields.putIfAbsent(it.groupValues[1], it.groupValues[2]) }
            Regex("""<input type="hidden"[^>]*value="([^"]*)"[^>]*name="([^"]+)"""")
                .findAll(form.groupValues[2]).forEach { fields.putIfAbsent(it.groupValues[2], it.groupValues[1]) }
            val script = Regex("""<script[^>]*src="((?:https?://[^"]*/)?[0-9a-f]{32}\.php)""").find(html)
                ?: throw IOException("hostuje no devuelve el script de preload")
            val size = Regex("""Download \.flac[\s\S]{0,200}?\(([\d.]+\s*(?:MB|KB))\)""").find(html)
            return HostujeForm(
                fileId = form.groupValues[1],
                fields = fields,
                preloadScriptSrc = script.groupValues[1],
                sizeBytes = parseSize(size?.groupValues?.get(1)),
            )
        }

        /** El script de preload llama `I<hex>('<ruta de imagen>')`; pedir esa ruta habilita el POST. */
        fun parsePreloadUrl(preloadScriptJs: String): String =
            Regex("""\bI[0-9a-f]{32}\('([^']+)'\)""").find(preloadScriptJs)?.groupValues?.get(1)
                ?: throw IOException("no se encontró la llamada de preload en el script de hostuje")

        /** Metadatos FLAC que hostuje muestra en la página (`Audio Flac extra info`). */
        fun parseFlacMeta(html: String): FlacMeta? {
            val block = html.substringAfter("Audio Flac extra info", "").takeIf { it.isNotEmpty() } ?: return null
            fun grab(re: Regex) = re.find(block)?.groupValues?.get(1)?.trim()
            return FlacMeta(
                artist = grab(Regex("""Artysta:\s*([^,<]+)""")),
                title = grab(Regex("""Tytuł:\s*([^,<]+)""")),
                sampleRateHz = grab(Regex("""próbkowania:\s*(\d+)\s*Hz"""))?.toInt(),
                channels = grab(Regex("""Kanały:\s*(\d+)"""))?.toInt(),
                bitsPerSample = grab(Regex("""Bits per sample:\s*(\d+)"""))?.toInt(),
                album = grab(Regex("""Album:\s*(.+?)\s+z roku\s+\d{4}""")),
                year = grab(Regex("""z roku\s+(\d{4})"""))?.toInt(),
                genre = grab(Regex("""gatunek:\s*(.+?),\s*ścieżka:""")),
                trackNumber = grab(Regex("""ścieżka:\s*(\d+)"""))?.toInt(),
            )
        }

        /** Del `Content-Disposition: attachment; filename="..."` saca el nombre de archivo. */
        fun parseDispositionFilename(header: String?): String? {
            if (header.isNullOrBlank()) return null
            return Regex("""filename\*?=(?:UTF-8''|")?([^";]+)""").find(header)?.groupValues?.get(1)
                ?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
        }

        /** El final de la cadena `/d/ -> f1/ -> hostuje` es `file.php?id=<hash>`; extrae el hash. */
        fun hostujeFileId(finalUrl: String): String = Regex("""file\.php\?id=([a-f0-9]{32})""").find(finalUrl)?.groupValues?.get(1)
            ?: throw IOException("la cadena de redirecciones no acabó en hostuje.net/file.php: $finalUrl")

        /** `18 MB`, `8.9 MB`, `720 KB` -> bytes. Etiqueta nula o ilegible -> 0. */
        fun parseSize(label: String?): Long {
            if (label == null) return 0L
            val m = Regex("""([\d.]+)\s*(MB|KB)""", RegexOption.IGNORE_CASE).find(label) ?: return 0L
            return (m.groupValues[1].toDouble() * if (m.groupValues[2].equals("MB", true)) 1_000_000 else 1_000).toLong()
        }

        /** Cabecera FLAC: `fLaC` + bloque STREAMINFO -> Hz, canales, bits y nº de muestras. */
        fun flacInfo(bytes: ByteArray): FlacInfo? {
            if (bytes.size < 4 + 4 + 18) return null
            if (!bytes.copyOfRange(0, 4).contentEquals("fLaC".toByteArray(Charsets.US_ASCII))) return null
            if (bytes[4].toInt() and 0x7F != 0) return null // tipo de bloque 0 = STREAMINFO
            var packed = 0L
            for (i in 0 until 8) packed = (packed shl 8) or (bytes[18 + i].toLong() and 0xFF)
            val sampleRateHz = (packed shr 44).toInt()
            if (sampleRateHz <= 0) return null
            return FlacInfo(
                sampleRateHz = sampleRateHz,
                channels = ((packed shr 41) and 0x7).toInt() + 1,
                bitsPerSample = ((packed shr 36) and 0x1F).toInt() + 1,
                totalSamples = packed and ((1L shl 36) - 1),
            )
        }

        /** La web nunca da la duración: se calcula del STREAMINFO (muestras / Hz). */
        fun durationMs(totalSamples: Long, sampleRateHz: Int): Long = if (sampleRateHz <= 0) 0L else totalSamples * 1000L / sampleRateHz

        // ------------------------------------------------------------- ranking

        /**
         * Convierte los hits en canciones. Primero las que tienen más palabras de la consulta (sin acentos ni signos) y, a
         * igual número, las que no son una versión que nadie pidió ("Karaoke", "Remix"). Empate -> las que dicen ser Hi-Res y
         * luego el orden de la web.
         */
        fun rank(query: String, hits: List<TrackHit>): List<RemoteTrack> {
            val asked = words(query)
            return hits.distinctBy { it.pageUrl }
                .map { it to words(it.title) }
                .filter { (_, name) -> name.any { it in asked } }
                .sortedWith(
                    compareByDescending<Pair<TrackHit, Set<String>>> { (_, name) -> asked.count { it in name } }
                        .thenBy { (_, name) -> name.count { it in VERSION_WORDS && it !in asked } }
                        .thenByDescending { (hit, _) -> HI_RES_TAG.containsMatchIn(hit.title) },
                )
                .map { (hit, _) -> hit.toRemote(asked) }
        }

        /** Palabras completas (que "a" no coincida dentro de "panic"), sin acentos: "Tití" y "Titi", "Don't" y "Dont". */
        private fun words(text: String): Set<String> = Regex("""[\p{L}\p{N}]+""")
            .findAll(withoutAccents(text.replace(APOSTROPHE_SPACE, "'")).replace(APOSTROPHES, "").lowercase())
            .map { it.value }.toSet()

        private fun withoutAccents(text: String): String =
            Normalizer.normalize(Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), ""), Normalizer.Form.NFC)

        /**
         * Nombre del archivo -> (artista, título). Quien lo subió le pone lo que quiere:
         * - `Panic! At The Disco - House of Memories.flac`
         * - `01. Artista - Título [24bit-96kHz].flac` y `Artista - Álbum - 05 - Título.flac`: sin número, álbum ni calidad.
         * - `Artista - Álbum - Título.flac`: se sabe que lo de en medio es el álbum si en la consulta ([asked]) no está.
         * - `Don_t_Stop`, `AC_DC`: "_" es un espacio o el signo que Windows no deja poner.
         */
        fun splitFileTitle(fileName: String, asked: Set<String> = emptySet()): Pair<String, String?> {
            val clean = cleanFileName(fileName)
            val parts = clean.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 2) return clean to null
            // "Taylor Swift - 22 - Live": un número que se buscó es el título, no la pista.
            val number = parts.indexOfLast { TRACK_NUMBER.matches(it) && it !in asked }
            val last = words(parts.last().replace(TITLE_NUMBER, ""))
            val title = when {
                number in 1 until parts.lastIndex -> parts.drop(number + 1)
                last.isNotEmpty() && asked.containsAll(last) && !asked.containsAll(words(parts[1])) -> parts.takeLast(1)
                else -> parts.drop(1)
            }
            return parts.first() to title.joinToString(" - ").replace(TITLE_NUMBER, "")
        }

        private fun cleanFileName(fileName: String): String {
            val name = fileName.trim().replace(Regex("""\.flac$""", RegexOption.IGNORE_CASE), "")
                .replace(APOSTROPHE_SPACE, "'")
                .replace('_', ' ')
                .replace(QUALITY_TAG, " ")
                .replace(Regex("""\s+[–—]\s+"""), " - ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            // Solo es número de pista si después quedan artista y título: "311 - Down" es el artista 311.
            val unnumbered = name.replace(LEADING_NUMBER, "")
            if (" - " in unnumbered) return unnumbered
            // "Artista-Título", todo pegado; con más guiones no se sabe cuál separa.
            val glued = GLUED_NAME.find(name) ?: return name
            return "${glued.groupValues[1].trim()} - ${glued.groupValues[2].trim()}"
        }

        /** Versiones que no son la canción de siempre; solo importan si no se pidieron. */
        private val VERSION_WORDS = setOf(
            "live", "vivo", "remix", "mix", "karaoke", "instrumental", "cover", "tribute", "acoustic", "acustico", "demo", "edit",
            "extended", "slowed", "sped", "nightcore",
        )
        private val APOSTROPHES = Regex("(?<=\\p{L})['’´`](?=\\p{L})")

        /** "Don_t", "It_s", "Don t", "L_amour": ahí iba un apóstrofo. */
        private val APOSTROPHE_SPACE = Regex(
            "(?<=\\p{L})_(?=(?:t|s|re|ve|ll)(?![\\p{L}\\p{N}]))|(?<=n) (?=t(?![\\p{L}\\p{N}]))|(?<=\\b[ld])_(?=\\p{L}{2})",
            RegexOption.IGNORE_CASE,
        )
        private val QUALITY_TAG = Regex(
            """[(\[{][^)\]}]*(?:\b(?:flac|lossless|hi-?res)\b|\d\s?-?bits?\b|\d\s?k?hz\b)[^)\]}]*[)\]}]""",
            RegexOption.IGNORE_CASE,
        )
        private val HI_RES_TAG = Regex(
            """\b(?:24|32)\s?-?bits?\b|\b(?:88|96|176|192)(?:[.,]\d)?\s?-?khz\b|\bhi-?res\b""",
            RegexOption.IGNORE_CASE,
        )
        private val LEADING_NUMBER = Regex("""^(?:[\[(]?(?:\d-)?\d{1,3}(?:[\]).]+|\s-(?=\s))\s*(?:-\s)?|0\d\s+|\d-\d{2}\s+)""")
        private val TRACK_NUMBER = Regex("""(?:\d-)?\d{1,2}""")
        private val TITLE_NUMBER = Regex("""^(?:0\d|\d{1,2}[.)])\s+(?=\S)""")
        private val GLUED_NAME = Regex("""^(?:\d{2}-)?([^-]+)-([^-]+)$""")

        private fun TrackHit.toRemote(asked: Set<String>): RemoteTrack {
            val (artist, title) = splitFileTitle(title, asked)
            return RemoteTrack(
                source = TrackSource.OWNED_FLAC,
                sourceId = pageUrl,
                title = title ?: artist,
                artist = artist,
                album = "",
                durationMs = 0L,
                downloadable = true,
                sizeBytes = sizeBytes.takeIf { it > 0 },
            )
        }

        /** También los códigos numéricos ("Don&#039;t", como los escribe PHP): sin eso el título no coincidía. */
        private fun htmlDecode(s: String): String = s
            .replace(Regex("&#(\\d{1,6});")) { String(Character.toChars(it.groupValues[1].toInt())) }
            .replace(Regex("&#[xX]([0-9a-fA-F]{1,5});")) { String(Character.toChars(it.groupValues[1].toInt(HEX))) }
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    // ------------------------------------------------------------ modelos

    /** Fila de búsqueda. */
    data class TrackHit(val title: String, val pageUrl: String, val sizeBytes: Long)

    /** Página de canción con el token opaco de descarga. */
    data class TrackPage(val fileName: String, val pageUrl: String, val sizeBytes: Long, val downloadUrl: String)

    /** Form de descarga de hostuje + script de preload que habilita el POST. */
    data class HostujeForm(val fileId: String, val fields: Map<String, String>, val preloadScriptSrc: String, val sizeBytes: Long)

    /** `Audio Flac extra info` de hostuje. */
    data class FlacMeta(
        val artist: String?,
        val title: String?,
        val sampleRateHz: Int?,
        val channels: Int?,
        val bitsPerSample: Int?,
        val album: String?,
        val year: Int?,
        val genre: String?,
        val trackNumber: Int?,
    )

    /** STREAMINFO del propio archivo. */
    data class FlacInfo(val sampleRateHz: Int, val channels: Int, val bitsPerSample: Int, val totalSamples: Long) {
        val durationMs: Long get() = durationMs(totalSamples, sampleRateHz)
    }

    // ----------------------------------------------------------------- HTTP

    /**
     * Cliente HTTP mínimo con cookies persistentes (necesarias para el reto anti-bot y la sesión
     * de hostuje). Decodifica flacmusicfinder como UTF-8 y hostuje como ISO-8859-2.
     */
    class Http {
        // ACCEPT_ORIGINAL_SERVER: el Set-Cookie de hostuje repite la cookie anti-bot para
        // .hostuje.net/.info/.org; si se envían las tres, el servidor rota la sesión en cada
        // petición y el POST acaba en "sesión expirada".
        private val cookies = CookieManager().apply { setCookiePolicy(CookiePolicy.ACCEPT_ORIGINAL_SERVER) }

        /** GET de flacmusicfinder resolviendo el reto anti-bot (`cid` + `load.gif`). */
        fun getFlacMusic(url: String): String {
            val first = getString(url, Charsets.UTF_8)
            val cid = CID.find(first)?.groupValues?.get(1) ?: return first
            getString("$BASE/load.gif?id=$cid", Charsets.UTF_8) // responde Set-Cookie: <hash>=OK
            val second = getString(url, Charsets.UTF_8)
            if (CID.containsMatchIn(second)) throw IOException("no se pudo superar el reto anti-bot de flacmusicfinder")
            return second
        }

        /** GET siguiendo toda la cadena `/d/ -> f1/ -> hostuje`; devuelve la URL final. */
        fun followRedirects(url: String, maxHops: Int = 10): String {
            var current = url
            repeat(maxHops) {
                val conn = open(current, redirect = false)
                storeCookies(current, conn)
                val location = conn.getHeaderField("Location")
                val code = conn.responseCode
                conn.disconnect()
                if (code in 300..399 && !location.isNullOrBlank()) {
                    current = URI(current).resolve(location).toString()
                } else {
                    return current
                }
            }
            throw IOException("demasiados redireccionamientos resolviendo $url")
        }

        /** GET de hostuje (la página declara ISO-8859-2). */
        fun getHostuje(url: String): String = getString(url, charset("ISO-8859-2"))

        /** GET genérico como texto UTF-8. */
        fun get(url: String): String = getString(url, Charsets.UTF_8)

        /** GET como bytes (para ojear cabeceras FLAC). */
        fun getBytes(url: String, maxBytes: Int = -1): ByteArray {
            val conn = open(url, redirect = true)
            storeCookies(url, conn)
            return conn.inputStream.use { readLimited(it, maxBytes) }
        }

        /** POST urlencoded SIN seguir redirecciones; devuelve el `Location` de la 302. */
        fun postForm(url: String, fields: Map<String, String>): String {
            val body = fields.entries.joinToString("&") {
                URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
            }
            val conn = open(url, redirect = false).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Referer", url)
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            storeCookies(url, conn)
            val code = conn.responseCode
            val location = conn.getHeaderField("Location")
            if (code in 300..399 && !location.isNullOrBlank()) return URI(url).resolve(location).toString()
            throw IOException("el POST de hostuje no devolvió 302 (code=$code)")
        }

        /**
         * Descarga en streaming al archivo destino. Lee el STREAMINFO de los primeros bytes
         * (la URL directa es de un solo uso, no se puede volver a pedir para ojearla).
         */
        fun streamToFile(url: String, target: File): FlacInfo? {
            val conn = open(url, redirect = true)
            storeCookies(url, conn)
            var info: FlacInfo? = null
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var head = ByteArray(0)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (head.size < STREAMINFO_BYTES) {
                            head += buffer.copyOfRange(0, minOf(n, STREAMINFO_BYTES - head.size))
                            if (head.size >= STREAMINFO_BYTES) info = flacInfo(head)
                        }
                        out.write(buffer, 0, n)
                    }
                    if (head.size < 4 || String(head, 0, 4, Charsets.US_ASCII) != "fLaC") {
                        throw IOException("lo descargado no es un FLAC válido")
                    }
                }
            }
            return info
        }

        /** Pide el archivo desde el byte [offset]. Sin comprimir: si no, Android no dice cuánto pesa. */
        internal fun openFile(url: String, offset: Long): FlacTransfer.Reply {
            val conn = open(url, redirect = true)
            conn.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) conn.setRequestProperty("Range", "bytes=$offset-")
            storeCookies(url, conn)
            return FlacTransfer.Reply(
                code = conn.responseCode,
                contentRange = conn.getHeaderField("Content-Range"),
                contentLength = conn.getHeaderField("Content-Length")?.toLongOrNull(),
                body = { conn.inputStream },
                onClose = conn::disconnect,
            )
        }

        // ------------------------------------------------------------ interna

        private fun getString(url: String, cs: Charset): String = String(getBytes(url), cs)

        private fun open(url: String, redirect: Boolean): HttpURLConnection {
            val uri = URI(url)
            val conn = uri.toURL().openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = redirect
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36",
            )
            val request = mapOf("Host" to listOfNotNull(uri.host))
            // una sola cabecera Cookie: si se mandan dos cabeceras separadas, PHP solo ve la última
            // (el PHPSESSID se pierde y el servidor rota la sesión en cada petición)
            cookies.get(uri, request)["Cookie"]?.joinToString("; ")?.takeIf { it.isNotBlank() }
                ?.let { conn.addRequestProperty("Cookie", it) }
            return conn
        }

        private fun storeCookies(url: String, conn: HttpURLConnection) {
            val headers = conn.headerFields ?: return
            runCatching { cookies.put(URI(url), headers.filterKeys { it != null }.mapKeys { it.key!! }) }
        }

        private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (maxBytes < 0 || out.size() < maxBytes) {
                val n = input.read(buffer, 0, if (maxBytes < 0) buffer.size else minOf(buffer.size, maxBytes - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }
}
