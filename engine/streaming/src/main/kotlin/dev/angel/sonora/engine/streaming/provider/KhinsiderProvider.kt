package dev.angel.sonora.engine.streaming.provider

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.net.get
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/*
 * MÚSICA DE VIDEOJUEGOS — todo lo de la página del dueño (khinsider.squid.wtf) está en este archivo: la dirección, la
 * búsqueda, la consulta de cada álbum, los enlaces de audio, la calidad de cada uno y su registro en la app. Sus
 * canciones salen en la búsqueda normal como las de las demás fuentes, y se escuchan y descargan igual.
 *
 * Cómo responde la página:
 *  - GET /api/search?q=…     → {"items":[{"title","url","icon","albumType","year"}]}   (solo busca álbumes)
 *  - GET /api/album?url=…    → {"name","coverUrl","primaryArtist","availableFormats","tracks":[{"number","title","duration","url"}]}
 *  - GET /api/resolve?url=…  → {"mp3":"…","flac":"…"}   (enlaces directos al archivo, en vgmtreasurechest.com)
 * La calidad la dice el propio archivo: del FLAC se leen sus primeros 42 bytes (bits y kHz); del MP3, su tamaño y la
 * duración dan los kbps. Así lo que se muestra es lo que llega, no una etiqueta.
 */

/** Las bandas sonoras de la página del dueño, como una fuente más del buscador. */
@Singleton
class KhinsiderProvider @Inject constructor(private val client: OkHttpClient) : SourceProvider {

    override val id = ProviderId.KHINSIDER

    /** Oculta a pedido del dueño (2.0.78): no sale en búsqueda, calidades ni Estado del servicio. */
    override fun isEnabled(settings: StreamingSettings) = false

    /** La página tarda: ~10 s en buscar y hasta ~20 s en abrir un álbum. Las demás fuentes salen antes. */
    override val searchTimeout = SEARCH_TIMEOUT_S.seconds

    /**
     * La página solo busca álbumes: se abren los primeros y sus canciones salen como resultados. Primero las que se
     * llaman como lo buscado; si ninguna, las del álbum que mejor coincide.
     */
    override suspend fun search(query: String, limit: Int): List<RemoteTrack> = coroutineScope {
        val albums = parseSearch(client.get(api("search", "q", query))).take(ALBUMS_PER_SEARCH)
        val opened = albums.map { found ->
            async { withTimeoutOrNull(ALBUM_TIMEOUT_MS) { runCatching { album(found.url) }.getOrNull() } }
        }.awaitAll().filterNotNull()
        rank(query, opened).take(limit)
    }

    override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = coroutineScope {
        val links = parseResolve(client.get(api("resolve", "url", track.sourceId)))
        val flac = links.flac?.let { async { flacCandidate(it) } }
        val mp3 = links.mp3?.let { async { mp3Candidate(it, track.durationMs) } }
        // De mejor a peor: el FLAC primero.
        listOfNotNull(flac?.await(), mp3?.await()).ifEmpty { throw IOException("La página no dio enlaces para ${track.title}") }
    }

    private suspend fun album(url: String): Album = parseAlbum(client.get(api("album", "url", url)), url)

    /** FLAC con sus bits y kHz reales; si no se pueden leer, sin ellos (igual se sabe que es sin pérdida). */
    private suspend fun flacCandidate(url: String): StreamCandidate {
        val head = withTimeoutOrNull(PROBE_TIMEOUT_MS) { runCatching { firstBytes(url, FLAC_HEADER_BYTES) }.getOrNull() }
        val info = head?.let { flacInfo(it.bytes) }
        return StreamCandidate(
            id,
            url,
            MIME_FLAC,
            sampleRateHz = info?.sampleRateHz,
            bitDepth = info?.bitDepth,
            sizeBytes = head?.totalBytes,
        )
    }

    /** MP3 con sus kbps promedio: tamaño del archivo entre la duración. */
    private suspend fun mp3Candidate(url: String, durationMs: Long): StreamCandidate {
        val head = withTimeoutOrNull(PROBE_TIMEOUT_MS) { runCatching { firstBytes(url, 1) }.getOrNull() }
        return StreamCandidate(
            id,
            url,
            MIME_MP3,
            bitrateKbps = head?.totalBytes?.let {
                mp3Kbps(it, durationMs)
            },
            sizeBytes = head?.totalBytes,
        )
    }

    /** Los primeros [count] bytes del archivo y su tamaño total, sin bajarlo entero. */
    private suspend fun firstBytes(url: String, count: Int): Head {
        val request = Request.Builder().url(url).header("Range", "bytes=0-${count - 1}").build()
        val response = client.newCall(request).await()
        return withContext(Dispatchers.IO) {
            response.use {
                if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                val total = it.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                Head(it.body.bytes().take(count).toByteArray(), total)
            }
        }
    }

    private class Head(val bytes: ByteArray, val totalBytes: Long?)

    internal data class AlbumHit(val title: String, val url: String)

    internal data class Album(val name: String, val artist: String, val coverUrl: String?, val tracks: List<Song>)

    internal data class Song(val number: Int, val title: String, val durationMs: Long, val url: String)

    internal data class Links(val mp3: String?, val flac: String?)

    internal data class FlacInfo(val sampleRateHz: Int, val bitDepth: Int)

    internal companion object {
        const val BASE = "https://khinsider.squid.wtf"
        const val MIME_FLAC = "audio/flac"
        const val MIME_MP3 = "audio/mpeg"

        /** Los álbumes que se abren por búsqueda: cada uno tarda de 0.4 a 5 s en la página. */
        const val ALBUMS_PER_SEARCH = 2
        const val ALBUM_TIMEOUT_MS = 30_000L
        const val SEARCH_TIMEOUT_S = 45
        const val PROBE_TIMEOUT_MS = 2_000L
        const val FLAC_HEADER_BYTES = 42
        private const val GENRE = "Videojuegos"
        private const val MS_PER_SECOND = 1000L
        private const val BITS_PER_BYTE = 8
        private const val SECONDS_PER_MINUTE = 60

        fun api(path: String, key: String, value: String) = "$BASE/api/$path".toHttpUrl().newBuilder().addQueryParameter(key, value).build()

        fun parseSearch(body: String): List<AlbumHit> = Json.parseToJsonElement(body).list("items").mapNotNull {
            AlbumHit(it.text("title") ?: return@mapNotNull null, it.text("url") ?: return@mapNotNull null)
        }

        fun parseAlbum(body: String, url: String): Album {
            val root = Json.parseToJsonElement(body)
            val name = root.text("name") ?: throw IOException(root.text("error") ?: "álbum sin nombre: $url")
            val tracks = root.list("tracks").mapIndexedNotNull { index, track ->
                Song(
                    number = track.text("number")?.toIntOrNull() ?: (index + 1),
                    title = track.text("title") ?: return@mapIndexedNotNull null,
                    durationMs = durationMs(track.text("duration")),
                    url = track.text("url") ?: return@mapIndexedNotNull null,
                )
            }
            val artist = root.text("primaryArtist") ?: root.text("albumArtist") ?: root.text("composers") ?: name
            return Album(name, artist, root.text("coverUrl"), tracks)
        }

        fun parseResolve(body: String): Links {
            val root = Json.parseToJsonElement(body)
            return Links(mp3 = root.text("mp3"), flac = root.text("flac"))
        }

        /** Primero las canciones que se llaman como lo buscado (de cualquier álbum); si ninguna, todas las del primero. */
        fun rank(query: String, albums: List<Album>): List<RemoteTrack> {
            val words = words(query)
            val all = albums.flatMap { album -> album.tracks.map { album to it } }
            val named = all.filter { (_, song) -> words.isNotEmpty() && words(song.title).containsAll(words) }
            val chosen = named.ifEmpty { albums.firstOrNull()?.let { album -> album.tracks.map { album to it } }.orEmpty() }
            return chosen.map { (album, song) -> song.toRemote(album) }
        }

        private fun Song.toRemote(album: Album) = RemoteTrack(
            source = TrackSource.KHINSIDER,
            sourceId = url,
            title = title,
            artist = album.artist,
            album = album.name,
            durationMs = durationMs,
            artworkUrl = album.coverUrl,
            genre = GENRE,
            downloadable = true,
        )

        /** STREAMINFO del FLAC: tras "fLaC" y 4 bytes de cabecera, la frecuencia (20 bits) y los bits por muestra (5 + 1). */
        @Suppress("MagicNumber")
        fun flacInfo(bytes: ByteArray): FlacInfo? {
            if (bytes.size < FLAC_HEADER_BYTES || String(bytes, 0, 4, Charsets.US_ASCII) != "fLaC") return null
            fun at(i: Int) = bytes[8 + i].toInt() and 0xFF
            val rate = (at(10) shl 12) or (at(11) shl 4) or (at(12) shr 4)
            val bits = (((at(12) and 1) shl 4) or (at(13) shr 4)) + 1
            return FlacInfo(rate, bits).takeIf { rate > 0 && bits in 8..32 }
        }

        /** kbps promedio (redondeado a los valores normales del MP3 si está cerca: 128, 192, 256, 320). */
        fun mp3Kbps(totalBytes: Long, durationMs: Long): Int? {
            if (durationMs <= 0 || totalBytes <= 0) return null
            val kbps = (totalBytes * BITS_PER_BYTE / durationMs).toInt()
            return STANDARD_KBPS.firstOrNull { kotlin.math.abs(it - kbps) <= it / KBPS_TOLERANCE_DIVISOR } ?: kbps
        }

        private val STANDARD_KBPS = listOf(64, 96, 128, 160, 192, 224, 256, 320)
        private const val KBPS_TOLERANCE_DIVISOR = 20

        /** "3:01" o "1:02:03" → milisegundos; 0 si no viene. */
        fun durationMs(text: String?): Long = text?.split(':')?.mapNotNull { it.trim().toLongOrNull() }?.takeIf { it.isNotEmpty() }
            ?.fold(0L) { total, part -> total * SECONDS_PER_MINUTE + part }?.times(MS_PER_SECOND) ?: 0L

        private fun words(text: String): Set<String> = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()

        private fun JsonElement.list(name: String): List<JsonElement> = ((this as? JsonObject)?.get(name) as? JsonArray).orEmpty()

        private fun JsonElement.text(name: String): String? = ((this as? JsonObject)?.get(name) as? JsonPrimitive)?.contentOrNull
    }
}

/** Registro en la app: la cadena y el buscador reciben las fuentes como conjunto (ver SourceProvider). */
@Module
@InstallIn(SingletonComponent::class)
abstract class KhinsiderModule {
    @Binds
    @IntoSet
    abstract fun khinsider(impl: KhinsiderProvider): SourceProvider
}
