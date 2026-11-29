package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.Track
import java.text.Normalizer

/**
 * Identidad de una canción sin importar de dónde venga: "Soda Stereo - De Música Ligera (Official Video)" del canal
 * "Soda Stereo VEVO" y "De música ligera" de Soda Stereo en tu teléfono son la misma.
 */
internal object SongIdentity {
    private val MARKS = Regex("\\p{Mn}+")
    private val DECORATIONS = Regex("[(\\[{][^)\\]}]*[)\\]}]")
    private val FEATURING = Regex("\\b(feat|ft|featuring)\\b.*$")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val CHANNEL_SUFFIX = Regex("(\\s*-\\s*topic|\\s*vevo|\\s*official|\\s*oficial)$")
    private val ARTIST_SEPARATORS = Regex(",|&|/|;|\\bfeat\\b\\.?|\\bft\\b\\.?|\\bfeaturing\\b")

    fun plain(text: String) = MARKS.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")

    /** Título sin adornos, "(feat. …)" ni el artista repetido al principio. */
    fun title(title: String, artist: String): String {
        val cleaned = NOT_WORD.replace(FEATURING.replace(DECORATIONS.replace(plain(title), " "), " "), " ").trim()
        val name = artist(artist)
        return if (name.isNotBlank() && cleaned.startsWith("$name ")) cleaned.removePrefix("$name ").trim() else cleaned
    }

    /** Nombre comparable: sin acentos ni el sufijo del canal ("Soda Stereo VEVO", "Soda Stereo - Topic"). */
    fun artist(artist: String): String = NOT_WORD.replace(CHANNEL_SUFFIX.replace(plain(artist).trim(), ""), " ").trim()

    /** Cada persona de "A, B feat. C". El nombre completo también cuenta ("Tyler, The Creator"). */
    fun artists(artist: String): Set<String> {
        val parts = plain(artist).split(ARTIST_SEPARATORS).map(::artist).filter { it.isNotBlank() }
        return (parts + artist(artist)).filter { it.isNotBlank() }.toSet()
    }

    fun key(title: String, artist: String): String = "${artist(artist)}|${title(title, artist)}"

    fun key(track: Track): String = key(track.title, track.artist)
}

/** Lo que ya tienes en el teléfono (archivos y descargas): eso no se recomienda, lo guardaste por algo. */
internal class PhoneLibrary(tracks: List<Track>) {
    val ids = tracks.mapTo(HashSet()) { it.id }

    private val byTitle: Map<String, List<Set<String>>> = tracks.groupBy(
        keySelector = { SongIdentity.title(it.title, it.artist) },
        valueTransform = { SongIdentity.artists(it.artist) },
    )

    fun contains(track: Track): Boolean = track.id in ids || contains(track.title, track.artist)

    fun contains(title: String, artist: String): Boolean {
        val found = byTitle[SongIdentity.title(title, artist)] ?: return false
        val wanted = SongIdentity.artists(artist)
        return found.any { names -> names.isEmpty() || wanted.isEmpty() || names.any { it in wanted } }
    }
}

/** Qué vale la pena recomendar de un catálogo: canciones, no recopilaciones de horas, karaokes ni tutoriales. */
internal object Recommendable {
    private val NOISE = Regex(
        "\\b(full album|album completo|disco completo|\\d+ hours?|\\d+ horas?|karaoke|reaction|reaccion|tutorial|playlist|" +
            "compilation|compilado)\\b",
    )

    /**
     * Videos que no son música aunque duren lo de una canción: entrevistas, reacciones, programas de TV, reseñas
     * ("El Estepario Siberiano Hears Nine Inch Nails For The First Time", "Jack Antonoff Talks…"). Se mira el título y
     * el canal (los programas de TV se reconocen por su nombre).
     */
    private val NOT_MUSIC = Regex(
        "\\b(interview|entrevista|podcasts?|talks|hears|for the first time|por primera vez|reacts|reacting|reaccionando|" +
            "review|resena|explains|explica|documentary|documental|behind the scenes|vlog|unboxing|como tocar|ever seen|" +
            "tonight show|late show|jimmy fallon|jimmy kimmel|colbert|drumeo|" +
            // Pódcasts, programas y audios hablados que se cuelan entre los "relacionados" de YouTube.
            "episodios?|episodes?|ep\\.? ?\\d+|capitulos? \\d+|temporada \\d+|season \\d+|full episode|programa completo|" +
            "audiolibros?|audiobooks?|asmr|guided meditation|meditacion guiada|sermon|predica|conferencia|ted ?x?talks?|tedx|" +
            "gameplay|walkthrough|lets play|official trailer|teaser|noticias|noticiero|" +
            "q ?& ?a|preguntas y respuestas|storytime|white noise|ruido blanco|rain sounds|sleep sounds|sonidos para dormir|" +
            "leccion|clase de|curso de|analisis|shorts|" +
            // Canales de noticias (salió "IS CASH DISAPPEARING IN MEXICO?" de El Heraldo de México). "news" sola no:
            // hay bandas que la llevan ("Huey Lewis and the News").
            "heraldo|milenio|televisa|tv azteca|latinus|cnn|bbc news|el financiero|bloomberg|reuters)\\b",
    )

    /**
     * Comerciales y anuncios de negocios que YouTube cuela entre lo "relacionado" (salió "cindys Florida LLC"): el canal
     * o el título traen la forma legal de una empresa o una palabra de publicidad.
     */
    private val ADVERTISING = Regex(
        "\\b(llc|l\\.l\\.c|pllc|inc|corp|corporation|gmbh|s\\.? ?a\\.? de c\\.? ?v|sa de cv|s\\.? de r\\.? ?l|" +
            "commercials?|comerciales?|infomercial|anuncios?|publicidad|publicitario|advert|advertisement|tv spot|" +
            "promocional|promotional|grand opening|now hiring|real estate|bienes raices|insurance|attorneys?|law firm|" +
            "abogados?)\\b",
    )

    /**
     * Los sellos, productoras y DJ sí son música aunque sean empresas ("… Records LLC", "Sony Music Entertainment Inc",
     * "DJ_AFTERBURNZ LLC"). "dj" puede ir pegado con guion bajo, que para la expresión es parte de la palabra.
     */
    private val MUSIC_BUSINESS = Regex(
        "\\b(records|recordings|music|musica|entertainment|studios?|productions|producciones)\\b|\\bdj(\\b|_)",
    )

    /**
     * Música hecha con IA (pedido del dueño, 28/11): lo que se anuncia como tal en el título o el canal ("AI Cover",
     * "hecha con IA", "Suno", "Udio", "(AI)", "inteligencia artificial"). "AI" sola no basta: hay artistas que se llaman
     * así (la cantante AI, Ai Otsuka). Lo que no lo dice no se puede saber: para eso está "No recomendar a <artista>".
     */
    private val AI_MADE = Regex(
        "\\b(ai|ia)[ -](covers?|versions?|versiones|songs?|music|musica|generated|generad[ao]s?|remix|mashup|voices?|voz|" +
            "vocals?|artists?|band|singer|cancion(es)?)\\b|" +
            "\\b(covers?|version|cancion|canciones|musica|remix|voz) (ai|ia)\\b|" +
            "\\b(generated|made|created|produced) (by|with) (an )?(ai|artificial intelligence)\\b|" +
            "\\b(hech|cread|generad|producid)[ao]s? (con|por) (ia|ai|inteligencia artificial)\\b|" +
            "\\binteligencia artificial\\b|\\bartificial intelligence\\b|\\b(suno|udio|sunoai)\\b|[(\\[](ai|ia)[)\\]]",
    )

    fun madeWithAi(title: String, artist: String = ""): Boolean =
        AI_MADE.containsMatchIn(SongIdentity.plain(title)) || AI_MADE.containsMatchIn(SongIdentity.plain(artist)) ||
            autoHandle(artist)

    /**
     * Un canal que se sigue llamando como el usuario que YouTube le puso solo ("sunilsarveya9906bg9", "user48213"): de
     * ahí salen las canciones en serie hechas con IA. Un artista de verdad no lleva 4 cifras seguidas pegadas al nombre
     * ("blink-182", "deadmau5" y "Sum 41" siguen pasando).
     */
    private fun autoHandle(artist: String): Boolean {
        val name = artist.trim().lowercase()
        return name.length >= AUTO_HANDLE_MIN && ' ' !in name && AUTO_HANDLE.matches(name)
    }

    private val AUTO_HANDLE = Regex("[a-z][a-z._-]*\\d{4,}[a-z0-9._-]*")
    private const val AUTO_HANDLE_MIN = 8

    /** Un nombre que es solo la forma legal ("LLC") es un artista que se llama así, no una empresa ("Fulano LLC"). */
    private val ONLY_LEGAL_FORM = Regex("(llc|inc|corp)")

    private fun advertises(text: String) = ADVERTISING.containsMatchIn(text) && !MUSIC_BUSINESS.containsMatchIn(text) &&
        !ONLY_LEGAL_FORM.matches(text.trim())

    /**
     * Sin importar la duración: el título y el canal no delatan un pódcast, entrevista, programa, audio hablado, un
     * anuncio ni música hecha con IA.
     */
    fun soundsLikeMusic(title: String, artist: String = ""): Boolean {
        val plainTitle = SongIdentity.plain(title)
        val plainArtist = SongIdentity.plain(artist)
        return !NOISE.containsMatchIn(plainTitle) && !NOT_MUSIC.containsMatchIn(plainTitle) &&
            !NOT_MUSIC.containsMatchIn(plainArtist) && !advertises(plainTitle) && !advertises(plainArtist) &&
            !madeWithAi(title, artist)
    }

    /**
     * El último filtro antes de mostrar o reproducir una recomendación: lo en línea también por duración (lo que ya
     * estaba guardado de antes, como algo que se recomendó en otra versión, pasa otra vez por aquí); lo del teléfono
     * solo por nombre, porque una canción tuya larga sigue siendo tuya.
     */
    fun isMusic(track: Track, config: RecommenderConfig): Boolean = if (track.isRemote) {
        allows(track.title, track.durationMs, config, track.artist)
    } else {
        soundsLikeMusic(track.title, track.artist)
    }

    fun allows(title: String, durationMs: Long, config: RecommenderConfig, artist: String = ""): Boolean {
        // 0 = la fuente no dio duración (no por eso se descarta).
        val rightLength = durationMs == 0L ||
            durationMs in config.minRecommendedDuration.inWholeMilliseconds..config.maxRecommendedDuration.inWholeMilliseconds
        return rightLength && soundsLikeMusic(title, artist)
    }
}
