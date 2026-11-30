package dev.angel.sonora.core.domain.model

import java.text.Normalizer

/**
 * Nombres de canciones limpios: para buscarlas en el mapa de la IA (ADR 0035) y para "Limpiar nombres de canciones".
 * Los archivos que ya estaban en el teléfono traen nombres como "05. Dejarte De Amar (Www.FlowActivo.Com)",
 * "ed_sheeran_shape_on_you_(vmuzice.com)_1",
 * "DNCE - Kissing Strangers (Audio) ft. Nicki Minaj" o "Devil Woman by Cliff Richard (Lyrics)", casi siempre con
 * "<unknown>" de artista; los canales de YouTube, "SodaStereoVEVO" o "Camila - Topic". Así no se encontraban y la IA
 * calculaba tu gusto con menos canciones (con las 521 del dueño, 29/11: de 32 % a 45 % con la ligera). La primera forma
 * siempre es la original.
 */
object SongNames {

    /** Pares (artista, título) a probar, de la más fiel a la más limpia, sin repetir. */
    fun variants(artist: String, title: String): List<Pair<String, String>> {
        val cleanArtist = cleanArtist(artist)
        val cleanTitle = cleanTitle(title)
        val found = LinkedHashSet<Pair<String, String>>()
        found += artist to title
        found += cleanArtist to cleanTitle
        found += cleanArtist to FEAT.replace(cleanTitle, "")
        // "ずっと真夜中でいいのに。『ヒューマノイド』MV": el título es lo que va entre 『』 o 「」.
        QUOTED.find(cleanTitle)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { found += cleanArtist to it }
        // "米津玄師 Kenshi Yonezu" → "Kenshi Yonezu"; "SodaStereoVEVO" → "Soda Stereo".
        NON_LATIN.replace(cleanArtist, " ").trim().takeIf { it.isNotEmpty() && it != cleanArtist }?.let {
            found += it to cleanTitle
        }
        if (' ' !in cleanArtist && CAMEL.containsMatchIn(cleanArtist)) found += CAMEL.replace(cleanArtist, "$1 $2") to cleanTitle
        // "Devil Woman by Cliff Richard".
        BY.split(cleanTitle, limit = 2).takeIf { it.size == 2 }?.let { (song, by) -> found += by to song }
        val dashed = DASH.split(cleanTitle, limit = 2).takeIf { it.size == 2 && it.all(String::isNotBlank) }
        if (dashed != null) {
            // "Artista - Canción" en el título: con el artista que dice ahí y, si el del archivo es otro, también con ese.
            val (left, right) = dashed.map(String::trim)
            found += left to right
            found += left to FEAT.replace(right, "")
            if (cleanArtist.isNotBlank()) found += cleanArtist to right
        } else if (cleanArtist.isBlank()) {
            // "ed sheeran shape on you": sin separador, el artista son las primeras palabras (hasta 4).
            val words = cleanTitle.split(SPACES).filter(String::isNotBlank)
            for (i in 1..minOf(MAX_ARTIST_WORDS, words.size - 1)) {
                found += words.take(i).joinToString(" ") to words.drop(i).joinToString(" ")
            }
        }
        return found.filter { (a, t) -> a.isNotBlank() && t.isNotBlank() }
    }

    /** Códigos de video de YouTube escritos en el nombre ("… [bFgkUKvlcXs]", "…_TtXMeMR81q4_1"). */
    fun youtubeIds(title: String): List<String> = YOUTUBE_ID.findAll(title).map { it.groupValues[1] }.toList()

    /** El título solo (sin artista conocido), para buscarlo por nombre si la base lo permite; null si es muy corto. */
    fun titleOnly(artist: String, title: String): String? =
        FEAT.replace(cleanTitle(title), "").takeIf { cleanArtist(artist).isBlank() && it.split(SPACES).count(String::isNotBlank) >= 2 }

    /** Sin número de pista, páginas de descarga, calidad, copias ("_1"), "(Official Video)", "Lyrics" ni guiones bajos. */
    fun cleanTitle(title: String): String {
        var text = SITES.replace(title.replace('$', 's'), " ")
        text = QUALITY.replace(text, " ")
        text = COPY.replace(text, "")
        text = YOUTUBE_ID_IN_NAME.replace(text, " ")
        // "carlos-rivera-quedarme-aqui": guiones en vez de espacios.
        if (' ' !in text.trim() && '-' in text && '_' !in text) text = text.replace('-', ' ')
        text = text.replace('_', ' ')
        text = WEB.replace(text, " ")
        text = EXTRAS.replace(text, " ")
        text = TRACK_NUMBER.replace(text, "")
        text = EMPTY_BRACKETS.replace(text, " ")
        text = GLUED.replace(text, " ")
        val beforeTail = SPACES.replace(text, " ").trim()
        repeat(TAIL_PASSES) { text = COPY.replace(TAIL.replace(SPACES.replace(text, " ").trim(), ""), "") }
        // Una canción que se llama así ("Mad", "Cover") no se queda sin título.
        val cleaned = SPACES.replace(text, " ").trim().trim('-', '–', '—', '+', ' ')
        return cleaned.ifEmpty { beforeTail.trim('-', '–', '—', '+', ' ') }
    }

    /** Sin "VEVO", "- Topic", "Official" ni páginas web; "Desconocido" o "<unknown>" no es un artista. */
    fun cleanArtist(artist: String): String {
        var text = artist.replace('_', ' ').replace('$', 's')
        text = WEB.replace(text, " ")
        text = CHANNEL_SUFFIX.replace(text, "")
        text = SPACES.replace(text, " ").trim()
        return if (UNKNOWN.matches(text)) "" else text
    }

    /** Un nombre que vale la pena limpiar: sin artista, con guiones bajos o con algo que la limpieza quita. */
    fun isMessy(artist: String, title: String): Boolean {
        val cleanArtist = cleanArtist(artist)
        val cleanTitle = cleanTitle(title)
        // "No Good · No Good", "к · к": el artista repite el título o el título no dice nada.
        val suspicious = cleanArtist.equals(cleanTitle, ignoreCase = true) || words(cleanTitle).joinToString("").length < MIN_TITLE_LETTERS
        return cleanArtist.isBlank() || '_' in title || suspicious || cleanTitle != SPACES.replace(title, " ").trim()
    }

    /**
     * Notas de voz ("+525598180169_20260803_095840"), grabaciones, efectos de sonido, tonos o algo de un segundo o de
     * una hora no son canciones: no se buscan ni cuentan para "con nombre real".
     */
    fun isSong(title: String, durationMs: Long): Boolean {
        val length = durationMs in 1 until MIN_SONG_MS || durationMs > MAX_SONG_MS
        return !length && !NOT_SONG.containsMatchIn(title)
    }

    /** Lo que se busca en internet para encontrar la canción: artista (si se sabe) y título limpios. */
    fun searchQuery(artist: String, title: String): String {
        val cleanArtist = cleanArtist(artist)
        val cleanTitle = cleanTitle(title)
        // "Parov Stelar Clap Your Hands · Parov Stelar Clap Your Hands": el artista repetido confunde a YouTube.
        val repeated = cleanArtist.isNotBlank() && cleanTitle.contains(cleanArtist, ignoreCase = true)
        return listOf(if (repeated) "" else cleanArtist, cleanTitle).filter(String::isNotBlank).joinToString(" ")
    }

    /** Palabras sin acentos, signos ni mayúsculas ("Café Tacvba" → cafe, tacvba), para comparar nombres. */
    fun words(text: String): List<String> {
        val plain = MARKS.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD), "")
        return NOT_WORD.split(plain).filter(String::isNotBlank)
    }

    private val MARKS = Regex("\\p{Mn}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private const val MAX_ARTIST_WORDS = 4
    private const val TAIL_PASSES = 3
    private const val MIN_TITLE_LETTERS = 2
    private const val MIN_SONG_MS = 30_000L
    private const val MAX_SONG_MS = 20L * 60 * 1000
    private val NOT_SONG = Regex(
        "^\\+?\\d[\\d_ -]{7,}$|^(?:aud|ptt|rec|voice)[-_]?\\d|\\b(?:recording|grabaci[oó]n|nota de voz|sound effect|efecto de sonido|" +
            "ringtone|tono de llamada)\\b",
        RegexOption.IGNORE_CASE,
    )

    /** "あぶくOFFICIAL VIDEO": lo mismo que [TAIL] pero pegado al título (sin espacio delante). */
    private val GLUED = Regex(
        "[-\\s]*(?:official\\s+(?:music\\s+)?video|music\\s+video|lyric\\s+video|official\\s+audio|audio\\s+stream)[-\\s]*$",
        RegexOption.IGNORE_CASE,
    )

    /** "05. ", "05 - ", "(05) ", "Track 05 - ", "1-05 " al inicio (no "1979" ni "22" solos: son títulos). */
    private val TRACK_NUMBER = Regex(
        "^\\s*(?:(?:track|pista)\\s*\\d{1,3}\\s*[.\\-_)]*\\s*|\\(?\\d{1,2}(?:-\\d{1,3})?\\)?\\s*[.\\-_)]\\s*|\\d{1,3}\\s+(?=\\p{L}))",
        RegexOption.IGNORE_CASE,
    )

    /** "(Www.FlowActivo.Com)", "[www.musica.mx]", "- www.x.net", "flowhot.net". */
    private val WEB = Regex(
        "[\\[(]?\\s*(?:https?://)?(?:www\\.)?[\\w-]+\\.(?:com|net|org|info|mx|co|es|ar|cl|pe|us|tv|me|biz|ru|pm|audio|app|io|to|cc|fm|su)" +
            "(?:\\.[a-z]{2})?\\b\\s*[\\])]?",
        RegexOption.IGNORE_CASE,
    )

    /** Páginas y programas de descarga: "y2mate.com - ", "y2mate_", "(vmuzice.com)", "ytmp3". */
    private val SITES = Regex(
        // Sin \b: el guion bajo cuenta como letra ("y2mate_amarte_te_dejo").
        "(?<![A-Za-z0-9])(?:y2mate|ytmp3|savefrom|savetube|mp3juices?|vmuzice|vmusice|flvto|onlymp3|tubidy|1to|" +
            "mp3flow|fdownload|juw|y2meta)" +
            "(?:\\.\\w+)?(?![A-Za-z0-9])\\s*[-_]?",
        RegexOption.IGNORE_CASE,
    )

    /** "(128 kbps)", "(MP3_320K)". */
    private val QUALITY = Regex("[\\[(]?\\s*(?:\\d{2,3}\\s*kbps|mp3[_ ]?\\d{3}k)\\s*[\\])]?", RegexOption.IGNORE_CASE)

    /** Copias del mismo archivo: "_1", " (1)" al final. */
    private val COPY = Regex("(?:[_ ]+\\d|\\s*\\(\\d\\))+\\s*$")

    /** Lo que agregan los videos y las páginas, entre paréntesis o corchetes. */
    private val EXTRAS = Regex(
        "[\\[(][^\\])]*\\b(?:official|oficial|video|v[ií]deo|audio|lyrics?|letra|hd|hq|4k|visuali[sz]er|mp3|320\\s?kbps)\\b[^\\])]*[\\])]",
        RegexOption.IGNORE_CASE,
    )

    /** Lo mismo sin paréntesis, al final: "… Lyrics Video HD", "+ lyrics", "Traducida al Español", "Cover". */
    private val TAIL = Regex(
        "(?:\\s*[-+]?\\s*\\b(?:lyrics?(?:\\s+video)?|letra|hd|hq|official\\s+(?:music\\s+)?video|video\\s+oficial|audio(?:\\s+oficial)?|" +
            "sub\\.?\\s+espa[nñ]ol|traducida\\s+al\\s+espa[nñ]ol|traducci[oó]n(?:-\\d)?|cover|" +
            "a?mv|pv|mad|creditless|subtitulado(?:\\s+al)?\\s+espa[nñ]ol)\\b\\.?)+\\s*$",
        RegexOption.IGNORE_CASE,
    )

    private val FEAT = Regex("\\s+(?:ft|feat|featuring)\\.?\\s+.*$", RegexOption.IGNORE_CASE)

    /** Un código de video lleva mayúsculas o cifras ("TtXMeMR81q4"); "shape_on_you" no es uno. */
    private const val ID = "(?=[A-Za-z0-9_-]{0,10}[A-Z0-9])[A-Za-z0-9_-]{11}"
    private val YOUTUBE_ID = Regex("(?:\\[|_)($ID)(?:]|(?:_\\d)?$)")
    private val YOUTUBE_ID_IN_NAME = Regex("_$ID$|\\[$ID]")
    private val EMPTY_BRACKETS = Regex("[\\[(]\\s*[\\])]")
    private val BY = Regex("\\s+by\\s+", RegexOption.IGNORE_CASE)
    private val NON_LATIN = Regex("[^\\u0000-\\u024F]+")
    private val CHANNEL_SUFFIX = Regex("\\s*(?:-\\s*topic|vevo|official|oficial|\\(official\\))\\s*$", RegexOption.IGNORE_CASE)
    private val UNKNOWN = Regex(
        "<?\\s*(?:unknown(?:\\s+artist)?|artista\\s+desconocido|desconocido|various\\s+artists|varios(?:\\s+artistas)?)\\s*>?",
        RegexOption.IGNORE_CASE,
    )
    private val CAMEL = Regex("(\\p{Ll})(\\p{Lu})")
    private val QUOTED = Regex("[『「]([^』」]+)[』」]")
    private val DASH = Regex("\\s+[-–—]\\s+")
    private val SPACES = Regex("\\s+")
}
