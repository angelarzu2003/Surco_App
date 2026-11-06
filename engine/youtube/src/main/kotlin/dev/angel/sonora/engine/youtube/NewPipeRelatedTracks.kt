package dev.angel.sonora.engine.youtube

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.RelatedTracksSource
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Lo que YouTube sugiere después de una canción: es lo que más se parece a "qué sigue" y conoce música que ni
 * sus artistas ni sus géneros dirían. Una canción de otra fuente o del teléfono se busca primero por su nombre.
 * Solo lee del proveedor; quitar este archivo deja al recomendador con sus otras fuentes.
 */
@Singleton
class NewPipeRelatedTracks @Inject constructor(private val newPipe: NewPipeProvider, private val settings: CurrentSettings) :
    RelatedTracksSource {

    override suspend fun relatedTo(track: Track, limit: Int): List<RemoteTrack> {
        if (!newPipe.isEnabled(settings.get())) return emptyList()
        val videoId = videoIdOf(track) ?: return emptyList()
        return newPipe.blocking {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "$WATCH_URL$videoId")
            // Sin transmisiones en vivo ni Shorts: entre los relacionados vienen programas y clips que no son canciones.
            // Tampoco lo casi sin vistas: ahí se cuelan los comerciales de negocios pequeños (-1 = YouTube no lo dijo).
            val items = info.relatedItems.filterIsInstance<StreamInfoItem>()
                .filter { it.streamType == StreamType.VIDEO_STREAM || it.streamType == StreamType.AUDIO_STREAM }
                .filterNot { it.isShortFormContent }
                .filter { it.viewCount < 0 || it.viewCount >= MIN_VIEWS }
            with(newPipe) { items.mapNotNull { it.toRemote() } }.take(limit)
        }
    }

    private suspend fun videoIdOf(track: Track): String? {
        RemoteTrack.parseUri(track.uri)?.let { (source, id) -> if (source == TrackSource.YOUTUBE) return id }
        val query = "${track.artist} ${track.title}".trim()
        return if (query.isEmpty()) null else newPipe.search(query, 1).firstOrNull()?.sourceId
    }

    private companion object {
        const val WATCH_URL = "https://www.youtube.com/watch?v="

        /** Una canción que YouTube sugiere después de otra casi siempre pasa de esto; un anuncio local, no. */
        const val MIN_VIEWS = 1_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RelatedTracksModule {
    /** "A continuación" de YouTube para el recomendador. */
    @Binds
    @IntoSet
    abstract fun relatedTracks(impl: NewPipeRelatedTracks): RelatedTracksSource
}
