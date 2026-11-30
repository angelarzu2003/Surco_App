package dev.angel.sonora.engine.recommender.ia

/**
 * Formas de escribir una canción para buscarla en el mapa de la IA (ADR 0035). Los archivos que ya estaban en el
 * teléfono traen nombres como "05. Dejarte De Amar (Www.FlowActivo.Com)", "Soda_Stereo_-_De_Musica_Ligera" o el artista
 * en el título con "<unknown>" como artista; los canales de YouTube, "SodaStereoVEVO" o "Camila - Topic". Así no se
 * encontraban y la IA calculaba tu gusto con menos canciones. La primera forma siempre es la original.
 */
internal object IaNames {

    /** Pares (artista, título) a probar, de la más fiel a la más limpia, sin repetir. */
    fun variants(artist: String, title: String): List<Pair<String, String>> {
        val cleanArtist = cleanArtist(artist)
        val cleanTitle = cleanTitle(title)
        val found = LinkedHashSet<Pair<String, String>>()
        found += artist to title
        found += cleanArtist to cleanTitle
        // Canales con el nombre pegado ("SodaStereoVEVO" → "Soda Stereo").
        if (' ' !in cleanArtist && CAMEL.containsMatchIn(cleanArtist)) found += CAMEL.replace(cleanArtist, "$1 $2") to cleanTitle
        // "Artista - Canción" en el título: con el artista que dice ahí y, si el del archivo es otro, también con ese.
        DASH.split(cleanTitle, limit = 2).takeIf { it.size == 2 && it.all(String::isNotBlank) }?.let { (left, right) ->
            val song = right.trim()
            found += left.trim() to song
            if (cleanArtist.isNotBlank()) found += cleanArtist to song
        }
        return found.filter { (a, t) -> a.isNotBlank() && t.isNotBlank() }
    }

    /** Sin número de pista, páginas web, "(Official Video)" y guiones bajos. */
    fun cleanTitle(title: String): String {
        var text = title.replace('_', ' ')
        text = WEB.replace(text, " ")
        text = EXTRAS.replace(text, " ")
        text = TRACK_NUMBER.replace(text, "")
        return SPACES.replace(text, " ").trim().trim('-', '–', '—', ' ')
    }

    /** Sin "VEVO", "- Topic", "Official" ni páginas web; "Desconocido" o "<unknown>" no es un artista. */
    fun cleanArtist(artist: String): String {
        var text = artist.replace('_', ' ')
        text = WEB.replace(text, " ")
        text = CHANNEL_SUFFIX.replace(text, "")
        text = SPACES.replace(text, " ").trim()
        return if (UNKNOWN.matches(text)) "" else text
    }

    /** "05. ", "05 - ", "(05) ", "Track 05 - ", "1-05 " al inicio (no "1979" ni "22" solos: son títulos). */
    private val TRACK_NUMBER = Regex(
        "^\\s*(?:(?:track|pista)\\s*\\d{1,3}\\s*[.\\-_)]*\\s*|\\(?\\d{1,2}(?:-\\d{1,3})?\\)?\\s*[.\\-_)]\\s*|\\d{1,3}\\s+(?=\\p{L}))",
        RegexOption.IGNORE_CASE,
    )

    /** "(Www.FlowActivo.Com)", "[www.musica.mx]", "- www.x.net", "flowhot.net". */
    private val WEB = Regex(
        "[\\[(]?\\s*(?:https?://)?(?:www\\.)?[\\w-]+\\.(?:com|net|org|info|mx|co|es|ar|cl|pe|us|tv|me|biz)(?:\\.[a-z]{2})?\\b\\s*[\\])]?",
        RegexOption.IGNORE_CASE,
    )

    /** Lo que agregan los videos y las páginas, entre paréntesis o corchetes. */
    private val EXTRAS = Regex(
        "[\\[(][^\\])]*\\b(?:official|oficial|video|v[ií]deo|audio|lyrics?|letra|hd|hq|4k|visuali[sz]er|mp3|320\\s?kbps)\\b[^\\])]*[\\])]",
        RegexOption.IGNORE_CASE,
    )

    private val CHANNEL_SUFFIX = Regex("\\s*(?:-\\s*topic|vevo|official|oficial|\\(official\\))\\s*$", RegexOption.IGNORE_CASE)
    private val UNKNOWN = Regex(
        "<?\\s*(?:unknown(?:\\s+artist)?|artista\\s+desconocido|desconocido|various\\s+artists|varios(?:\\s+artistas)?)\\s*>?",
        RegexOption.IGNORE_CASE,
    )
    private val CAMEL = Regex("(\\p{Ll})(\\p{Lu})")
    private val DASH = Regex("\\s+[-–—]\\s+")
    private val SPACES = Regex("\\s+")
}
