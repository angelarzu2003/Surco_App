package dev.angel.sonora.engine.youtube

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Lo que sigue después de una canción: la radio de YouTube Music ("RDAMVM" + id), que solo trae canciones del mismo
 * estilo. Los "relacionados" de YouTube quedan de respaldo: ahí vienen noticias, podcasts y videos largos (para "Unholy
 * Dreams", 1 de 15 era música). Una canción de otra fuente o del teléfono se busca primero por su nombre. Solo lee del
 * proveedor; quitar este archivo deja al recomendador con sus otras fuentes.
 */
@Singleton
class NewPipeRelatedTracks @Inject constructor(
    private val newPipe: NewPipeProvider,
    private val settings: CurrentSettings,
    private val musicRadio: YouTubeMusicRadio,
) : RelatedTracksSource {

    override suspend fun relatedTo(track: Track, limit: Int): List<RemoteTrack> {
        if (!newPipe.isEnabled(settings.get())) return emptyList()
        val videoId = videoIdOf(track) ?: return emptyList()
        // Primero la radio de music.youtube.com: nombres bien escritos y solo artistas oficiales. Si YouTube la cambia o
        // falla, la de siempre (NewPipe) y, al final, "A continuación".
        val official = try {
            musicRadio.radio(videoId).filter { it.durationMs in 1..MAX_SONG_SECONDS * MS_PER_SECOND }
        } catch (e: IOException) {
            Faults.note(ErrorCode.SOURCE_RELATED, e)
            emptyList()
        } catch (e: IllegalArgumentException) {
            // Respuesta que no es JSON (YouTube cambió).
            Faults.note(ErrorCode.SOURCE_RELATED, e)
            emptyList()
        }
        if (official.size >= MIN_OFFICIAL_RADIO) return official.take(limit)
        return newPipe.blocking {
            val radio = try {
                musicRadio(videoId)
            } catch (e: ExtractionException) {
                Faults.note(ErrorCode.SOURCE_RELATED, e)
                emptyList()
            } catch (e: IOException) {
                Faults.note(ErrorCode.SOURCE_RELATED, e)
                emptyList()
            }
            val items = radio.ifEmpty { watchNext(videoId) }
            with(newPipe) { items.mapNotNull { it.toRemote() } }.take(limit)
        }
    }

    /** La radio de YouTube Music de esa canción, sin la canción misma. */
    private fun musicRadio(videoId: String): List<StreamInfoItem> =
        PlaylistInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$videoId&list=$MUSIC_RADIO$videoId")
            .relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filterNot { it.url.contains(videoId) }
            .filter(::looksLikeSong)

    /**
     * "A continuación" de YouTube, solo si la radio falla. Sin transmisiones en vivo, Shorts, videos largos ni lo casi
     * sin vistas (ahí se cuelan comerciales de negocios pequeños; -1 = YouTube no lo dijo).
     */
    private fun watchNext(videoId: String): List<StreamInfoItem> =
        StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$videoId").relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter(::looksLikeSong)
            .filter(::looksLikeMusicVideo)
            .filter(::uploadedByArtist)
            .filter { it.viewCount < 0 || it.viewCount >= MIN_VIEWS }

    private fun looksLikeSong(item: StreamInfoItem): Boolean =
        (item.streamType == StreamType.VIDEO_STREAM || item.streamType == StreamType.AUDIO_STREAM) &&
            !item.isShortFormContent &&
            item.duration in 1..MAX_SONG_SECONDS

    /**
     * En "A continuación" se cuela de todo: en la prueba del 28/11 salió en Inicio "IS CASH DISAPPEARING IN MEXICO? …"
     * (El Heraldo de México). Solo pasa lo que se ve como canción por el título ("Artista - Canción", "Official",
     * "Lyrics", "feat.") o por el canal ("- Topic", "VEVO", "Records", "Music").
     */
    private fun looksLikeMusicVideo(item: StreamInfoItem): Boolean =
        MUSIC_TITLE.containsMatchIn(item.name.orEmpty()) || MUSIC_CHANNEL.containsMatchIn(item.uploaderName.orEmpty().trim())

    /**
     * Siempre el artista original (pedido del dueño, 05/12): en "A continuación" vienen canales de letras y de
     * recopilaciones que resuben canciones ajenas ("Farruko - Pepas (Letra/Lyrics)" de 7clouds, "NUEVAYoL - Bad Bunny"
     * de lyricer). Pasa lo de un canal "- Topic" o VEVO y lo que sube el propio artista (o su sello, si el título lo nombra).
     */
    private fun uploadedByArtist(item: StreamInfoItem): Boolean {
        val channel = item.uploaderName.orEmpty().trim()
        if (OFFICIAL_CHANNEL.containsMatchIn(channel)) return true
        val name = item.name.orEmpty()
        if (LYRICS.containsMatchIn(name) && !item.isUploaderVerified) return false
        val artist = key(YouTubeCommon.creditedArtist(channel, name).substringBefore(" feat. "))
        val uploader = key(channel)
        return artist.isNotEmpty() && uploader.isNotEmpty() && (artist.contains(uploader) || uploader.contains(artist))
    }

    private fun key(text: String) = text.lowercase().replace(NOT_WORD, "")

    private suspend fun videoIdOf(track: Track): String? {
        RemoteTrack.parseUri(track.uri)?.let { (source, id) -> if (source == TrackSource.YOUTUBE) return id }
        val query = "${track.artist} ${track.title}".trim()
        return if (query.isEmpty()) null else newPipe.search(query, 1).firstOrNull()?.sourceId
    }

    private companion object {
        const val WATCH_URL = "https://www.youtube.com/watch?v="

        /** Prefijo de las radios de YouTube Music ("Radio de esta canción"). */
        const val MUSIC_RADIO = "RDAMVM"

        /** Una canción que YouTube sugiere después de otra casi siempre pasa de esto; un anuncio local, no. */
        const val MIN_VIEWS = 1_000L

        /** 12 min: más que casi cualquier canción; los programas, podcasts y recopilaciones duran más. */
        const val MAX_SONG_SECONDS = 12L * 60

        const val MS_PER_SECOND = 1000L

        /** Con menos, la radio oficial vino casi vacía: mejor la de siempre. */
        const val MIN_OFFICIAL_RADIO = 5

        val MUSIC_TITLE = Regex(
            "\\s[-–—]\\s|\\b(official|oficial|lyrics?|letra|audio|visualizer|feat|ft|remix|cover|acoustic)\\b",
            RegexOption.IGNORE_CASE,
        )
        val OFFICIAL_CHANNEL = Regex("""(\s-\s*topic|vevo)$""", RegexOption.IGNORE_CASE)
        val LYRICS = Regex(
            """\b(lyrics?|letra|testo|paroles|tradu[cç][aã]o|traducci[oó]n|sub espa[nñ]ol|8d|slowed|sped up|nightcore)\b""",
            RegexOption.IGNORE_CASE,
        )
        val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
        val MUSIC_CHANNEL = Regex("(-\\s*topic|vevo|records|recordings|music|musica|official)$", RegexOption.IGNORE_CASE)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RelatedTracksModule {
    /** La radio de YouTube Music para el recomendador. */
    @Binds
    @IntoSet
    abstract fun relatedTracks(impl: NewPipeRelatedTracks): RelatedTracksSource
}
