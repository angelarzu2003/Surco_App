package dev.angel.sonora.engine.streaming.artwork

import android.graphics.BitmapFactory
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.getJson
import dev.angel.sonora.engine.streaming.net.read
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reconoce una canción del teléfono por su nombre y trae su portada:
 * 1. [SongNameParser] limpia el nombre y arma varias búsquedas (de la más precisa a la más recortada).
 * 2. Cada búsqueda va a Deezer, luego a YouTube Music (Plan A, si está activo; entiende muy bien los nombres
 *    de video) y luego a iTunes (solo las dos primeras: permite ~20 consultas por minuto; un nombre en japonés o
 *    coreano se busca en la tienda de ese país, que tiene los títulos en su alfabeto: "いのちの食べ方", no "Inochi No
 *    Tabekata").
 * 3. [SongMatcher] confirma cada resultado por título, artista y duración; el primero con el artista confirmado gana.
 *    Uno que solo coincide en título y duración vale solo si ningún otro artista tiene esa canción con una duración
 *    parecida ("Steal Away" la cantan varios), o si es muchísimo más escuchado que cualquier otra versión con ese
 *    título (el original contra sus covers: "Death of a Bachelor").
 * Si el nombre trae el id del video de YouTube (y2mate), primero se pregunta a YouTube el título y el canal de ese
 * video: así se sabe el artista aunque el nombre del archivo no lo diga. Y si no aparece y el nombre trae algo que ningún
 * catálogo entiende ("432Hz", "[sitio.com]"), se busca otra vez sin eso ([NameNoise]).
 * Ninguno pide clave; solo viaja el nombre de la canción. Las portadas se piden a ~1000 px (nítidas en pantalla
 * completa); si la que se encontró es más chica, [bestArtwork] busca la misma canción en otro catálogo.
 */
@Singleton
class OnlineArtworkSearch @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
) : ArtworkSearch {

    override suspend fun identify(query: SongQuery): SongMatch? {
        val found = lookUp(query)
        if (found != null && !found.fromVideo) return found.toMatch(query)
        // Quien la volvió a subir "en 432Hz" solo tiene un video; sin eso en el nombre sale la de verdad, con su portada.
        val clean = NameNoise.without(query.title)?.let { lookUp(query.copy(title = it)) }
        return (clean ?: found)?.toMatch(query)
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun lookUp(query: SongQuery): SongCandidate? {
        val current = settings.get()
        val fromFile = SongNameParser.parse(query.title, query.artist)
        val name = fromFile.videoId?.takeIf { current.youtubeEnabled }?.let { videoName(it) }?.let(fromFile::plus) ?: fromFile
        val youtube = youtubeMusic()
        val sameTitle = mutableListOf<Pair<SongCandidate, SongMatcher.Verdict>>()
        // Un video de la canción no trae portada: solo vale si ningún catálogo la tiene. Con uno, a YouTube ya no se le pregunta más.
        var video: SongCandidate? = null
        var answered = false
        var lastError: Exception? = null
        for ((index, text) in name.queries.withIndex()) {
            val catalogs = buildList<suspend () -> List<SongCandidate>> {
                add { deezer(text) }
                if (video == null) youtube?.let { provider -> add { youtube(provider, text) } }
                if (index < ITUNES_QUERIES) add { itunes(text) }
            }
            for (catalog in catalogs) {
                val candidates = try {
                    catalog()
                } catch (e: CancellationException) {
                    throw e
                } catch (
                    // Un catálogo caído o al límite no impide preguntar a los demás.
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    lastError = e
                    continue
                }
                answered = true
                val judged = candidates.withIndex().mapNotNull { (rank, candidate) ->
                    // A igual puntaje, el que el catálogo puso más arriba.
                    SongMatcher.judge(name, query.durationMs, candidate)
                        ?.let { candidate to it.copy(score = it.score - rank * RANK_PENALTY) }
                }
                val (videos, songs) = judged.filter { it.second.accepted && it.second.artistConfirmed }
                    .sortedByDescending { it.second.score }
                    .partition { it.first.fromVideo }
                songs.firstOrNull()?.let { return it.first }
                video = video ?: videos.firstOrNull()?.first
                sameTitle += judged
            }
        }
        (video ?: onlyTitleMatch(sameTitle))?.let { return it }
        if (!answered && lastError != null) throw IOException("Ningún catálogo respondió", lastError)
        return null
    }

    private fun SongCandidate.toMatch(query: SongQuery? = null) = SongMatch(
        title = title,
        artist = artist,
        album = album,
        artworkUrl = artworkUrl,
        renameSuggested = query != null &&
            (SongNameParser.looksMessy(query.title, query.artist) || NameNoise.namesSite(query.title)),
        genre = genre,
    )

    /**
     * Para elegir a mano: los primeros resultados de cada catálogo, sin filtrar por coincidencia; sin repetidos. Se les pregunta
     * a todos a la vez (uno tras otro, con YouTube Music sin contestar, tardaba 8 s) y basta con que conteste uno.
     */
    override suspend fun candidates(text: String, limit: Int): List<SongMatch> {
        val query = SongNameParser.parse(NameNoise.without(text) ?: text, "").queries.firstOrNull() ?: return emptyList()
        val youtube = youtubeMusic()
        val catalogs = listOfNotNull<suspend () -> List<SongCandidate>>(
            { deezer(query) },
            youtube?.let { provider -> suspend { youtube(provider, query) } },
            { itunes(query) },
        )
        val answers = coroutineScope {
            catalogs.map { catalog -> async { nullOnFault(ErrorCode.LIBRARY_ARTWORK) { catalog() } } }.awaitAll()
        }
        if (answers.all { it == null }) throw IOException("Ningún catálogo respondió")
        return answers.flatMap { it.orEmpty().take(PER_CATALOG) }
            .filter { it.artworkUrl.isNotBlank() }
            .distinctBy { "${SongNameParser.words(it.title).joinToString(" ")}|${SongNameParser.words(it.artist).joinToString(" ")}" }
            .take(limit)
            .map { it.toMatch() }
    }

    /**
     * Sin el artista en el nombre: la de duración casi idéntica, si ningún otro artista tiene esa canción con una
     * duración parecida o si es muchísimo más escuchada (en Deezer) que la de cualquier otro artista con ese título.
     */
    private fun onlyTitleMatch(sameTitle: List<Pair<SongCandidate, SongMatcher.Verdict>>): SongCandidate? {
        val (best, _) = sameTitle.filter { it.second.accepted && it.second.exact }.maxByOrNull { it.second.score } ?: return null
        val artist = SongNameParser.words(best.artist)
        val others = sameTitle.map { it.first }.filter { SongNameParser.words(it.artist) != artist }
        val closeOthers = sameTitle.filter { it.second.accepted && SongNameParser.words(it.first.artist) != artist }
        val dominant = best.popularity > 0 && others.all { it.popularity * DOMINANCE <= best.popularity }
        return best.takeIf { closeOthers.isEmpty() || dominant }
    }

    /**
     * Título y canal del video de YouTube (oEmbed: público, sin clave): "Steal Away" de "JD McPherson - Topic".
     * null si no se pudo (sin red, video borrado): se sigue solo con el nombre del archivo.
     */
    private suspend fun videoName(videoId: String): SongNameParser.Parsed? = try {
        val url = config.youtubeOembedUrl.toHttpUrl().newBuilder()
            .addQueryParameter("url", "https://www.youtube.com/watch?v=$videoId")
            .addQueryParameter("format", "json")
            .build()
        val video = client.getJson(url, YouTubeOembed.serializer())
        val channel = video.authorName.replace(CHANNEL_SUFFIX, "").trim()
        // Si el título ya trae "Artista - Canción", el canal suele ser un sello o un canal de letras: sobra.
        SongNameParser.parse(video.title, if (video.title.contains(" - ")) "" else channel)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
        null
    }

    private suspend fun deezer(text: String): List<SongCandidate> {
        val url = "${config.deezerApiUrl}/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", text)
            .addQueryParameter("limit", "$MAX_RESULTS")
            .build()
        val response = client.getJson(url, DeezerSearch.serializer())
        // Deezer responde 200 con {"error":…} cuando se pasa del límite: eso es "no se pudo", no "no existe".
        response.error?.let { throw IOException("Deezer: ${it.message}") }
        return response.data.map {
            SongCandidate(
                title = it.title,
                artist = it.artist?.name.orEmpty(),
                album = it.album?.title.orEmpty(),
                durationMs = it.duration * MS_PER_SECOND,
                artworkUrl = (it.album?.coverXl ?: it.album?.coverBig).orEmpty(),
                popularity = it.rank,
            )
        }
    }

    private suspend fun itunes(text: String): List<SongCandidate> {
        val url = config.itunesSearchUrl.toHttpUrl().newBuilder()
            .addQueryParameter("term", text)
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "$MAX_RESULTS")
            .apply { storeFor(text)?.let { addQueryParameter("country", it) } }
            .build()
        return client.getJson(url, ItunesSearch.serializer()).results.map {
            // iTunes da 100×100, pero el mismo archivo existe al tamaño que se pida en la URL.
            val artwork = it.artworkUrl100.orEmpty().replace(ITUNES_SIZE, "${ITUNES_TARGET_PX}x${ITUNES_TARGET_PX}bb")
            SongCandidate(it.trackName, it.artistName, it.collectionName, it.trackTimeMillis, artwork, genre = it.primaryGenreName)
        }
    }

    /** La tienda de iTunes del idioma del nombre (null = la de siempre). */
    private fun storeFor(text: String): String? {
        val scripts = text.map { Character.UnicodeScript.of(it.code) }.toSet()
        return when {
            Character.UnicodeScript.HANGUL in scripts -> "KR"
            scripts.any { it in JAPANESE } -> "JP"
            else -> null
        }
    }

    /**
     * YouTube Music: la "miniatura" de una canción es la portada cuadrada de su álbum; la de un video (salen cuando entre las
     * canciones no está lo buscado) es un cuadro del video.
     */
    private suspend fun youtube(provider: SourceProvider, text: String): List<SongCandidate> = provider.search(text, MAX_RESULTS).map {
        val image = it.artworkUrl.orEmpty()
        SongCandidate(it.title, it.artist, it.album, it.durationMs, image, fromVideo = VIDEO_FRAME.containsMatchIn(image))
    }

    private suspend fun youtubeMusic(): SourceProvider? {
        val current = settings.get()
        return YOUTUBE_MUSIC.firstNotNullOfOrNull { id -> providers.firstOrNull { it.id == id && it.isEnabled(current) } }
    }

    /** Elegida a mano o la única que hay: se acepta aunque no sea HD; solo se rechaza una miniatura. */
    override suspend fun download(url: String): ByteArray {
        val bytes = largeFrame(url) ?: fetch(url)
        val side = smallestSide(bytes)
        if (side in 1 until MIN_ACCEPTED_PX) throw IOException("Carátula demasiado pequeña (${side}px)")
        return bytes
    }

    /**
     * El cuadro de un video llega de 225 px de alto y se rechazaba por chico: elegirlo a mano no hacía nada. YouTube guarda el
     * mismo en 720 px si el video es HD. null si [url] no es de un video o si ese no lo tiene.
     */
    private suspend fun largeFrame(url: String): ByteArray? {
        val (site, video) = VIDEO_FRAME.find(url)?.destructured ?: return null
        return try {
            fetch("${site}vi/$video/$LARGE_FRAME")
        } catch (
            // Un video que no es HD contesta 404: queda la imagen de siempre.
            @Suppress("SwallowedException") e: IOException,
        ) {
            null
        }
    }

    /**
     * Antes una portada de menos de 600 px se rechazaba como si fallara la red: la canción no quedaba resuelta, se volvía
     * a buscar en cada recorrido y diez seguidas pausaban la búsqueda. Ahora se prefiere HD sin exigirlo: si la del
     * catálogo que la reconoció es pequeña, se prueba la misma canción en los otros (solo en ese caso) y, si ninguno
     * la tiene en HD, se queda la más grande.
     */
    override suspend fun bestArtwork(match: SongMatch): ByteArray? {
        val pick = Pick()
        if (match.artworkUrl.isNotBlank() && pick.offer(match.artworkUrl)) return pick.best
        for (catalog in otherCatalogs()) {
            val url = sameSongIn(catalog, match) ?: continue
            if (url != match.artworkUrl && pick.offer(url)) return pick.best
        }
        pick.lastError?.takeUnless { pick.downloaded }?.let { throw IOException("No se pudo bajar la carátula", it) }
        return pick.best
    }

    /** Se queda con la portada más grande de las que se prueban. */
    private inner class Pick {
        var best: ByteArray? = null
        var downloaded = false
        var lastError: Exception? = null
        private var bestSide = 0

        /** true = ya es HD (o no se pudo medir): no hace falta seguir buscando. */
        suspend fun offer(url: String): Boolean {
            val bytes = try {
                fetch(url)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                lastError = e
                return false
            }
            downloaded = true
            val side = smallestSide(bytes)
            if (side == 0 || side >= MIN_HD_PX) {
                best = bytes
                return true
            }
            if (side >= MIN_ACCEPTED_PX && side > bestSide) {
                best = bytes
                bestSide = side
            }
            return false
        }
    }

    private suspend fun otherCatalogs(): List<suspend (String) -> List<SongCandidate>> {
        val youtube = youtubeMusic()
        return listOfNotNull<suspend (String) -> List<SongCandidate>>(
            { text -> deezer(text) },
            { text -> itunes(text) },
            youtube?.let { provider -> { text -> youtube(provider, text) } },
        )
    }

    /** La portada de la misma canción (mismo título y artista) en otro catálogo; null si no está o no respondió. */
    private suspend fun sameSongIn(catalog: suspend (String) -> List<SongCandidate>, match: SongMatch): String? {
        val title = SongNameParser.words(match.title)
        val artist = SongNameParser.words(match.artist)
        val found = try {
            catalog("${match.artist} ${match.title}".trim())
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
            return null
        }
        return found.firstOrNull { candidate ->
            candidate.artworkUrl.isNotBlank() && SongNameParser.words(candidate.title) == title &&
                SongNameParser.words(candidate.artist).containsAll(artist)
        }?.artworkUrl
    }

    private suspend fun fetch(url: String): ByteArray {
        val request = Request.Builder().url(url).build()
        return client.newCall(request).read { response ->
            val body = response.body
            val problem = when {
                !response.isSuccessful -> "HTTP ${response.code}"
                body.contentType()?.type != "image" -> "no es una imagen (${body.contentType()})"
                body.contentLength() > MAX_IMAGE_BYTES -> "demasiado grande (${body.contentLength()} bytes)"
                else -> null
            }
            if (problem != null) throw IOException("Carátula: $problem")
            // Sin Content-Length el tamaño se ve al leer: se para en el tope, no después de llenar la memoria.
            if (body.source().request(MAX_IMAGE_BYTES + 1)) throw IOException("Carátula: demasiado grande")
            body.bytes()
        }
    }

    /** El lado más corto de la imagen sin decodificarla entera; 0 si no se pudo leer. */
    private fun smallestSide(bytes: ByteArray): Int {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return minOf(options.outWidth, options.outHeight).coerceAtLeast(0)
    }

    private companion object {
        const val MAX_RESULTS = 25
        const val ITUNES_QUERIES = 2
        const val ITUNES_SIZE = "100x100bb"

        /** 1000 px como la "cover_xl" de Deezer: nítida en pantalla completa y ~30 % más ligera que 1200. */
        const val ITUNES_TARGET_PX = 1000
        const val MAX_IMAGE_BYTES = 6L * 1024 * 1024

        /** Menos que esto se ve borroso en el reproductor: se prueba la misma canción en otro catálogo. */
        const val MIN_HD_PX = 600

        /** Menos que esto es una miniatura: no se guarda ni aunque sea lo único. */
        const val MIN_ACCEPTED_PX = 300
        const val MS_PER_SECOND = 1000L
        const val RANK_PENALTY = 0.01

        /** Resultados de cada catálogo al elegir a mano. */
        const val PER_CATALOG = 6

        val JAPANESE = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HAN)

        /** Cuántas veces más escuchada que cualquier otra versión para tomarla por el original. */
        const val DOMINANCE = 3

        /** Las fuentes de YouTube que buscan en YouTube Music, en orden de preferencia. */
        val YOUTUBE_MUSIC = listOf(ProviderId.NEWPIPE)

        /** "https://i.ytimg.com/vi/ZkxYknDjd64/sddefault.jpg?…": la imagen de un video, con su id. */
        val VIDEO_FRAME = Regex("^(.*ytimg\\.com/)vi(?:_webp)?/([\\w-]{11})/")
        const val LARGE_FRAME = "hq720.jpg"

        /** "JD McPherson - Topic", "ZeddVEVO", "Caravan Palace Official": lo que sobra del nombre del canal. */
        val CHANNEL_SUFFIX = Regex("\\s*-\\s*Topic$|VEVO$|\\s+Official$|\\s+Oficial$", RegexOption.IGNORE_CASE)
    }
}

@Serializable
internal data class YouTubeOembed(val title: String = "", @SerialName("author_name") val authorName: String = "")

@Serializable
internal data class DeezerSearch(val data: List<DeezerTrack> = emptyList(), val error: DeezerError? = null)

@Serializable
internal data class DeezerTrack(
    val title: String = "",
    val duration: Long = 0,
    /** Qué tanto se escucha en Deezer. */
    val rank: Long = 0,
    val artist: DeezerArtist? = null,
    val album: DeezerAlbum? = null,
)

@Serializable
internal data class DeezerArtist(val name: String = "")

/** Deezer da la portada en varios tamaños: "cover_xl" es 1000 × 1000 (la de 500 se veía borrosa en pantalla completa). */
@Serializable
internal data class DeezerAlbum(
    val title: String = "",
    @SerialName("cover_big") val coverBig: String? = null,
    @SerialName("cover_xl") val coverXl: String? = null,
)

@Serializable
internal data class DeezerError(val message: String = "")

@Serializable
internal data class ItunesSearch(val results: List<ItunesTrack> = emptyList())

@Serializable
internal data class ItunesTrack(
    val trackName: String = "",
    val artistName: String = "",
    val collectionName: String = "",
    val trackTimeMillis: Long = 0,
    val artworkUrl100: String? = null,
    val primaryGenreName: String? = null,
)
