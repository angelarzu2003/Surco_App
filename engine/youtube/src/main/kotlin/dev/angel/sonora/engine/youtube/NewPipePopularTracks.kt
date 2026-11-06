package dev.angel.sonora.engine.youtube

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.streaming.PopularTracksSource
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Lo más escuchado de una búsqueda en YouTube Music, con sus reproducciones. La búsqueda de "canciones" no dice
 * cuántas tiene cada una; la de videos musicales sí (son las mismas canciones, con su video oficial o de letra), así
 * que se busca ahí y se ordena de más a menos vistas. Solo lee del proveedor; quitar este archivo deja "Música
 * popular" con los primeros resultados de cada búsqueda.
 */
@Singleton
class NewPipePopularTracks @Inject constructor(private val newPipe: NewPipeProvider, private val settings: CurrentSettings) :
    PopularTracksSource {

    override suspend fun popular(query: String, limit: Int): List<RemoteTrack> {
        if (!newPipe.isEnabled(settings.get())) return emptyList()
        return newPipe.blocking {
            val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS), "")
            extractor.fetchPage()
            val items = extractor.initialPage.items.filterIsInstance<StreamInfoItem>()
                .filter { it.streamType == StreamType.VIDEO_STREAM || it.streamType == StreamType.AUDIO_STREAM }
                .filterNot { it.isShortFormContent }
            with(newPipe) { items.mapNotNull { it.toRemote() } }
                .filter { (it.views ?: 0) > 0 }
                .sortedByDescending { it.views }
                .take(limit)
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class PopularTracksModule {
    /** "Lo más popular" de YouTube Music para la cola. */
    @Binds
    @IntoSet
    abstract fun popularTracks(impl: NewPipePopularTracks): PopularTracksSource
}
