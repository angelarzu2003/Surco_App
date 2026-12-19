package dev.angel.sonora.core.domain.model

/**
 * Las portadas en línea en su mejor tamaño. Se aplica al mostrarlas (no al guardarlas), así también mejoran las que ya
 * están guardadas en la biblioteca. [candidates] da el orden en que se prueban: si la más grande no existe (YouTube no
 * tiene maxresdefault de todos los videos), se pasa a la siguiente.
 */
object ArtworkUrls {
    /** YouTube Music y canales: el tamaño va en la URL ("=w120-h120-l90-rj", "=s120"). */
    private val GOOGLE_SIZE = Regex("=(w\\d+-h\\d+|s\\d+)")
    private const val GOOGLE_HD = "=w1200-h1200"

    /** Miniaturas de video: i.ytimg.com/vi/<id>/<tamaño>.jpg (o vi_webp/….webp). */
    private val YT_THUMB = Regex("^https://i\\d?\\.ytimg\\.com/vi(?:_webp)?/([A-Za-z0-9_-]{11})/[a-z0-9]+\\.(?:jpg|webp)(?:\\?.*)?$")

    /**
     * Las dos primeras son 16:9 sin franjas negras (las dos de 1280×720), las otras 4:3 con franjas. hq720 va primero:
     * existe en casi todos los videos HD y maxresdefault falta en muchos; cada una que falta era una vuelta más a la red
     * antes de ver la portada (en Inicio, con la red lenta, tardaban en salir).
     */
    private val YT_SIZES = listOf("hq720", "maxresdefault", "sddefault", "hqdefault")

    /** Audius sirve 150, 480 y 1000 px con el mismo nombre de archivo. */
    private val AUDIUS_SIZE = Regex("/(150x150|480x480)\\.jpg$")

    /** La mejor primero y, al final, la original (por si las demás no existen). */
    fun candidates(url: String?): List<String> {
        if (url.isNullOrBlank()) return emptyList()
        YT_THUMB.find(url)?.let { match ->
            val id = match.groupValues[1]
            return (YT_SIZES.map { "https://i.ytimg.com/vi/$id/$it.jpg" } + url).distinct()
        }
        val better = when {
            ("googleusercontent.com" in url || "ggpht.com" in url) && GOOGLE_SIZE.containsMatchIn(
                url,
            ) -> url.replace(GOOGLE_SIZE, GOOGLE_HD)

            AUDIUS_SIZE.containsMatchIn(url) -> url.replace(AUDIUS_SIZE, "/1000x1000.jpg")

            else -> url
        }
        return listOf(better, url).distinct()
    }

    /** La más grande que casi seguro existe (para la notificación y el widget, que no pueden probar varias). */
    fun best(url: String?): String? {
        val all = candidates(url)
        // De YouTube, hq720 existe en casi todos los videos HD; maxresdefault falta en muchos.
        return all.firstOrNull { "/hq720." in it } ?: all.firstOrNull()
    }
}
