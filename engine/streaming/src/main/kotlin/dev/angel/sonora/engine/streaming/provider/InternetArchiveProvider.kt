package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.chain.LruCache
import dev.angel.sonora.engine.streaming.net.MS_PER_SECOND
import dev.angel.sonora.engine.streaming.net.getJson
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * [Internet Archive](https://archive.org): sellos independientes (netlabels), música con licencia Creative Commons y
 * conciertos en vivo que sus artistas permiten, muchos en FLAC. No pide clave ni registro. Cada "item" es un disco o un
 * concierto: se buscan items y se entregan sus canciones. El id de una canción es "item/archivo".
 */
@Singleton
class InternetArchiveProvider @Inject constructor(private val client: OkHttpClient, private val config: StreamingConfig) : SourceProvider {

    override val id = ProviderId.ARCHIVE

    /** Los últimos discos leídos: buscar ya trae lo que después pide reproducir. */
    private val known = LruCache<String, ArchiveMetadata>(KNOWN_ITEMS)

    /** Los discos de los últimos artistas: "Mejorar calidad" pregunta una vez por canción. */
    private val records = LruCache<String, List<String>>(KNOWN_ARTISTS)

    override fun isEnabled(settings: StreamingSettings) = settings.archiveEnabled

    override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
        // Solo letras y números: un apóstrofo o una diagonal ("Guns N' Roses", "AC/DC") rompen su buscador.
        val safe = UNSAFE.replace(query, " ").trim().takeIf { it.isNotEmpty() } ?: return emptyList()
        val items = items("($safe)", sort = null, rows = SEARCH_ITEMS)
        val words = query.lowercase().split(' ').filter { it.length > 1 }
        // Primero las canciones cuyo título o artista dice lo que se buscó; luego el resto de esos discos.
        return tracksOf(items)
            .sortedByDescending { track -> words.count { "${track.title} ${track.artist}".lowercase().contains(it) } }
            .take(limit)
    }

    /**
     * Su buscador mira la ficha del disco, no los nombres de sus canciones: por "artista título" casi ningún disco de los
     * sellos libres salía (3 de 19 en 24 bits) y por su artista, 11 (26/12/2026). Solo los sellos, que Internet Archive
     * revisa: entre lo que sube cualquiera hay copias de discos comerciales. Los conciertos sí salen por su nombre.
     */
    override suspend fun songsBy(artist: String): List<RemoteTrack> {
        // En minúsculas: un "AND" u "OR" en el nombre sería una orden para su buscador.
        val safe = UNSAFE.replace(artist, " ").trim().lowercase().takeIf { it.isNotEmpty() } ?: return emptyList()
        val found = records[safe]
            ?: items("creator:($safe) AND $LOSSLESS_LABELS", sort = null, rows = ARTIST_ITEMS).also { records[safe] = it }
        return tracksOf(found)
    }

    override suspend fun trending(genre: ExploreGenre?, limit: Int): List<RemoteTrack> {
        val filter = genre?.let { "subject:(${it.jamendoTag})" } ?: "*:*"
        return tracksOf(items(filter, sort = "downloads desc", rows = TRENDING_ITEMS)).shuffled().take(limit)
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
        val identifier = track.sourceId.substringBefore('/')
        val file = track.sourceId.substringAfter('/')
        val stem = file.substringBeforeLast('.')
        // La misma canción suele estar en FLAC, MP3 y Ogg: de mejor a peor.
        val versions = metadata(identifier).files
            .filter { it.name.substringBeforeLast('.') == stem && it.playable }
            .sortedBy { FORMATS.indexOf(it.format) }
            .map { f ->
                StreamCandidate(
                    provider = id,
                    url = downloadUrl(identifier, f.name),
                    mimeType = f.mime,
                    bitrateKbps = f.number("bitrate")?.toInt()?.takeIf { f.mime != MIME_FLAC },
                    // Sin esto uno de 24 bits se veía "Sin pérdida" y, si también estaba el normal, desaparecía de la lista.
                    bitDepth = HI_RES_BITS.takeIf { f.format == HI_RES_FORMAT },
                    sizeBytes = f.number("size")?.toLong(),
                )
            }
        if (versions.isEmpty()) throw IOException("Internet Archive ya no tiene ${track.sourceId}")
        return versions
    }

    private suspend fun items(filter: String, sort: String?, rows: Int): List<String> {
        val url = config.archiveSearchUrl.toHttpUrl().newBuilder()
            .addQueryParameter("q", "$filter AND $OPEN_MUSIC")
            .addQueryParameter("fl[]", "identifier")
            .apply { sort?.let { addQueryParameter("sort[]", it) } }
            .addQueryParameter("rows", "$rows")
            .addQueryParameter("output", "json")
            .build()
        return client.getJson(url, ArchiveSearch.serializer()).response.docs.map { it.identifier }
    }

    /** Las canciones de cada disco, en paralelo y en el orden de la búsqueda. */
    private suspend fun tracksOf(identifiers: List<String>): List<RemoteTrack> = coroutineScope {
        identifiers.map { identifier ->
            async(Dispatchers.IO) {
                // Un disco lento o dañado no se lleva a los demás: antes la búsqueda entera se quedaba sin respuesta.
                withTimeoutOrNull(ITEM_LIMIT) {
                    runCatching { toTracks(identifier, metadata(identifier)) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(emptyList())
                }.orEmpty()
            }
        }.awaitAll().flatten()
    }

    private suspend fun metadata(identifier: String): ArchiveMetadata = known[identifier]
        ?: client.getJson("${config.archiveMetadataUrl}/$identifier".toHttpUrl(), ArchiveMetadata.serializer())
            .also { known[identifier] = it }

    /** Una canción por archivo original de audio (las copias en otros formatos se ofrecen al reproducir). */
    private fun toTracks(identifier: String, item: ArchiveMetadata): List<RemoteTrack> {
        val album = item.metadata.text("title").orEmpty()
        val albumArtist = item.metadata.text("creator").orEmpty()
        val collections = item.metadata.texts("collection")
        val live = CONCERTS in collections
        val license = item.metadata.text("licenseurl")
        val originals = item.files.filter { it.source == "original" && it.playable }
        // Si el original es FLAC, se lista ese; si no hay originales de audio, las copias en MP3.
        val listed = originals.ifEmpty { item.files.filter { it.format == "VBR MP3" && it.playable } }
        return listed.sortedBy { it.trackNumber() ?: Int.MAX_VALUE }.map { f ->
            RemoteTrack(
                source = TrackSource.ARCHIVE,
                sourceId = "$identifier/${f.name}",
                title = f.title?.let(::cleanTitle)?.takeIf { it.isNotBlank() } ?: f.name.substringBeforeLast('.').replace('_', ' '),
                // En los conciertos el artista de cada archivo suele ser basura ("Unknown Artist", el nombre del archivo).
                artist = listOf(albumArtist.takeIf { live }, f.artist, f.creator, albumArtist)
                    .firstOrNull { !it.isNullOrBlank() }.orEmpty(),
                album = album,
                durationMs = f.durationMs(),
                artworkUrl = "${config.archiveImageUrl}/$identifier",
                downloadable = STREAM_ONLY !in collections,
                licenseUrl = license,
                live = live,
                // Un disco comercial subido sin licencia es la copia de alguien ("Queen - A Night At The Opera" de "Free
                // Lossless Audio Codec File"): no compite con la versión oficial. Los conciertos y lo de licencia libre sí.
                official = false.takeIf { !live && license == null },
                sizeBytes = f.number("size")?.toLong(),
            )
        }.filter { it.durationMs in 1..MAX_SONG_MS }
    }

    private fun downloadUrl(identifier: String, file: String): String = config.archiveDownloadUrl.toHttpUrl().newBuilder()
        .addPathSegment(identifier)
        .addPathSegments(file)
        .build()
        .toString()

    internal companion object {
        /**
         * Solo música que se puede compartir: sellos independientes, conciertos (tienen su propio tipo, "etree") y lo
         * publicado con licencia Creative Commons. La colección general trae discos comerciales subidos por particulares.
         */
        const val OPEN_MUSIC = "mediatype:(audio OR etree) AND (collection:(netlabels OR etree) OR " +
            "(collection:(audio_music OR opensource_audio) AND licenseurl:*creativecommons*))"
        const val CONCERTS = "etree"

        /** Conciertos que el artista deja escuchar pero no descargar. */
        const val STREAM_ONLY = "stream_only"

        /** Más largo es una sesión o un programa entero, no una canción. */
        const val MAX_SONG_MS = 20L * 60 * 1000
        const val SEARCH_ITEMS = 6
        const val ARTIST_ITEMS = 8
        private val UNSAFE = Regex("[^\\p{L}\\p{N}\\s]+")

        /** Lo que se espera a un disco; la búsqueda completa tiene 10 s. */
        private val ITEM_LIMIT = 8.seconds

        /** "04 The Bidding" y "Ripple->" (sigue con la otra): el número y la flecha no son del título. */
        private val TRACK_NUMBER = Regex("^0\\d\\s*[-.]?\\s+")
        private val SEGUE = Regex("\\s*-?>+\\s*$")

        fun cleanTitle(title: String): String = title.replace(TRACK_NUMBER, "").replace(SEGUE, "").trim()

        const val KNOWN_ITEMS = 24
        const val KNOWN_ARTISTS = 200
        const val TRENDING_ITEMS = 4
        const val MIME_FLAC = "audio/flac"

        const val HI_RES_FORMAT = "24bit Flac"
        const val HI_RES_BITS = 24

        /** Los discos sin pérdida de los sellos libres, los de 24 bits primero. */
        const val LOSSLESS_LABELS = "collection:(netlabels) AND (format:(\"$HI_RES_FORMAT\")^20 OR format:(Flac))"

        /** De mejor a peor; lo que no está aquí no se reproduce. */
        val FORMATS = listOf("Flac", HI_RES_FORMAT, "VBR MP3", "MP3", "320Kbps MP3", "256Kbps MP3", "128Kbps MP3", "Ogg Vorbis")
    }
}

@Serializable
internal data class ArchiveSearch(val response: ArchiveSearchResponse = ArchiveSearchResponse())

@Serializable
internal data class ArchiveSearchResponse(val docs: List<ArchiveDoc> = emptyList())

@Serializable
internal data class ArchiveDoc(val identifier: String)

/** Los campos de metadatos pueden venir como texto o como lista de textos. */
@Serializable
internal data class ArchiveMetadata(val metadata: Map<String, JsonElement> = emptyMap(), val files: List<ArchiveFile> = emptyList())

@Serializable
internal data class ArchiveFile(
    val name: String,
    val source: String? = null,
    val format: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val creator: String? = null,
    /** "3", "3/15" o "03". */
    val track: String? = null,
    /** Segundos ("240.9") o minutos y segundos ("4:01"). */
    val length: String? = null,
    val size: String? = null,
    val bitrate: String? = null,
    /** "true" en los archivos que no se entregan sin permiso. */
    val private: String? = null,
) {
    val playable: Boolean get() = mime != null && private != "true"

    val mime: String?
        get() = when {
            // Solo los formatos conocidos: "Flac FingerPrint" es un texto y no audio.
            format == null || format !in InternetArchiveProvider.FORMATS -> null

            format.contains("Flac") -> "audio/flac"

            format.contains("MP3") -> "audio/mpeg"

            format == "Ogg Vorbis" -> "audio/ogg"

            else -> null
        }

    fun trackNumber(): Int? = track?.substringBefore('/')?.trim()?.toIntOrNull()

    fun number(field: String): Double? = when (field) {
        "size" -> size
        "bitrate" -> bitrate
        else -> null
    }?.toDoubleOrNull()

    fun durationMs(): Long {
        val text = length ?: return 0
        val parts = text.split(':').map { it.toDoubleOrNull() ?: return 0 }
        val seconds = parts.fold(0.0) { total, part -> total * SECONDS_PER_MINUTE + part }
        return (seconds * MS_PER_SECOND).toLong()
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60
    }
}

/** Todos los textos de un campo que puede venir como texto o como lista. */
internal fun Map<String, JsonElement>.texts(key: String): List<String> = when (val value = this[key]) {
    is JsonPrimitive -> listOfNotNull(value.contentOrNull)
    is kotlinx.serialization.json.JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
    else -> emptyList()
}

/** Un campo de metadatos como texto (si es lista, el primero). */
internal fun Map<String, JsonElement>.text(key: String): String? = when (val value = this[key]) {
    is JsonPrimitive -> value.contentOrNull
    is kotlinx.serialization.json.JsonArray -> value.firstOrNull()?.jsonPrimitive?.contentOrNull
    else -> null
}
