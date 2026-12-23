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
    private val GOOGLE_STEPS = listOf(240, 544)

    /** Miniaturas de video: i.ytimg.com/vi/<id>/<tamaño>.jpg (o vi_webp/….webp). */
    private val YT_THUMB = Regex("^https://i\\d?\\.ytimg\\.com/vi(?:_webp)?/([A-Za-z0-9_-]{11})/[a-z0-9]+\\.(?:jpg|webp)(?:\\?.*)?$")

    /**
     * Las dos primeras son 16:9 sin franjas negras (las dos de 1280×720), las otras 4:3 con franjas. hq720 va primero:
     * existe en casi todos los videos HD y maxresdefault falta en muchos; cada una que falta era una vuelta más a la red
     * antes de ver la portada (en Inicio, con la red lenta, tardaban en salir).
     */
    private val YT_SIZES = listOf("hq720", "maxresdefault", "sddefault", "hqdefault")
    private const val YT_HD = "/hq720.jpg"

    /** 320×180, también 16:9 sin franjas; existe en todos los videos. */
    private const val YT_SMALL = "/mqdefault.jpg"
    private const val YT_SMALL_HEIGHT = 180

    /** Audius sirve 150, 480 y 1000 px con el mismo nombre de archivo. */
    private val AUDIUS_SIZE = Regex("/(150x150|480x480)\\.jpg$")
    private const val AUDIUS_HD = "/1000x1000.jpg"
    private val AUDIUS_STEPS = listOf(150, 480)

    /** Portada de Audius: https://<nodo>/content/<cid>/<tamaño>.jpg. El cid es el mismo en cualquier nodo. */
    private val AUDIUS_CONTENT = Regex("^https://([^/]+)/content/([A-Za-z0-9]+)/(?:150x150|480x480|1000x1000)\\.jpg$")

    /**
     * El nodo principal de Audius entrega cualquier portada por su cid. Los nodos de terceros que guarda cada canción se
     * caen o cambian (20/12: audius-creator-16.theblueprint.xyz sin responder, la portada quedaba vacía para siempre).
     */
    private const val AUDIUS_MAIN_NODE = "creatornode.audius.co"

    /** La mejor primero (en Audius, la del nodo principal) y, al final, la original (por si las demás no existen). */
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

            AUDIUS_SIZE.containsMatchIn(url) -> url.replace(AUDIUS_SIZE, AUDIUS_HD)

            else -> url
        }
        // El nodo principal de Audius primero: esperar a uno caído dejaba el hueco gris en las listas (22/12).
        return (audiusMainNode(url) + better + url).distinct()
    }

    /** Lo que identifica una portada en línea sin contar su tamaño (ni el nodo, en Audius); null si no es de internet. */
    fun key(url: String): String? = when {
        !url.startsWith("https://") -> null

        else ->
            YT_THUMB.find(url)?.let { "yt/${it.groupValues[1]}" }
                ?: AUDIUS_CONTENT.find(url)?.let { "audius/${it.groupValues[2]}" }
                ?: GOOGLE_SIZE.find(url)?.let { url.substring(0, it.range.first) }
                ?: url
    }

    /** La misma portada de Audius en el nodo principal, por si el nodo guardado ya no responde. */
    private fun audiusMainNode(url: String): List<String> {
        val match = AUDIUS_CONTENT.find(url) ?: return emptyList()
        if (match.groupValues[1] == AUDIUS_MAIN_NODE) return emptyList()
        return listOf("https://$AUDIUS_MAIN_NODE/content/${match.groupValues[2]}/1000x1000.jpg")
    }

    /**
     * [url] en el tamaño justo para verse de [px] de lado, o null si ya está bien así. Solo achica: en una lista bastan
     * unos 140 px y se bajaban portadas de 1200. Pocos tamaños ([GOOGLE_STEPS]) para que varias pantallas compartan la
     * misma imagen guardada.
     */
    fun sized(url: String, px: Int): String? {
        if (px <= 0) return null
        val smaller = when {
            GOOGLE_HD in url -> GOOGLE_STEPS.firstOrNull { it >= px }?.let { url.replace(GOOGLE_HD, "=w$it-h$it") }
            YT_HD in url && px <= YT_SMALL_HEIGHT -> url.replace(YT_HD, YT_SMALL)
            AUDIUS_HD in url -> AUDIUS_STEPS.firstOrNull { it >= px }?.let { url.replace(AUDIUS_HD, "/${it}x$it.jpg") }
            else -> null
        }
        return smaller?.takeIf { it != url }
    }

    /** La más grande que casi seguro existe (para la notificación y el widget, que no pueden probar varias). */
    fun best(url: String?): String? {
        val all = candidates(url)
        // De YouTube, hq720 existe en casi todos los videos HD; maxresdefault falta en muchos.
        // De Audius, el nodo principal (los de terceros se caen).
        return all.firstOrNull { "/hq720." in it } ?: all.firstOrNull { AUDIUS_MAIN_NODE in it } ?: all.firstOrNull()
    }
}
