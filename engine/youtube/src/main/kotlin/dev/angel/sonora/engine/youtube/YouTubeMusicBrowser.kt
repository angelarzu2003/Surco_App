package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.streaming.OnlineAlbum
import dev.angel.sonora.core.domain.streaming.OnlineAlbumDetail
import dev.angel.sonora.core.domain.streaming.OnlineArtist
import dev.angel.sonora.core.domain.streaming.OnlineBrowser
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import dev.angel.sonora.engine.streaming.provider.YouTubeCommon
import javax.inject.Inject
import javax.inject.Singleton
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Álbumes y artistas de YouTube Music con NewPipe, como la búsqueda de canciones de [NewPipeProvider]. */
@Singleton
class YouTubeMusicBrowser @Inject constructor(private val newPipe: NewPipeProvider, private val settings: CurrentSettings) :
    OnlineBrowser {

    private val recentAlbums = RecentAnswers<OnlineAlbum>()
    private val recentArtists = RecentAnswers<OnlineArtist>()

    override suspend fun albums(query: String): List<OnlineAlbum> =
        if (enabled()) recentAlbums.getOrAsk(query) { findAlbums(query) } else emptyList()

    override suspend fun artists(query: String): List<OnlineArtist> =
        if (enabled()) recentArtists.getOrAsk(query) { findArtists(query) } else emptyList()

    private suspend fun findAlbums(query: String): List<OnlineAlbum> =
        search<PlaylistInfoItem>(query, YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS).map { item ->
            OnlineAlbum(
                url = item.url,
                title = albumTitle(item.name),
                artist = YouTubeCommon.cleanArtist(item.uploaderName.orEmpty()),
                artworkUrl = item.thumbnails.best(),
            )
        }.distinctBy { it.url }

    private suspend fun findArtists(query: String): List<OnlineArtist> {
        val found = search<ChannelInfoItem>(query, YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS).mapIndexed { index, item ->
            OfficialArtists.Candidate(
                url = item.url,
                name = item.name.orEmpty(),
                artworkUrl = item.thumbnails.best(),
                verified = item.isVerified,
                subscribers = item.subscriberCount,
                position = index,
            )
        }
        // Un resultado por artista y el oficial primero (no el canal automático ni los de fans).
        return OfficialArtists.rank(query, found).map {
            OnlineArtist(url = it.url, name = YouTubeCommon.cleanArtist(it.name), artworkUrl = it.artworkUrl)
        }.distinctBy { it.url }
    }

    override suspend fun album(url: String): OnlineAlbumDetail = newPipe.blocking {
        val info = PlaylistInfo.getInfo(ServiceList.YouTube, url)
        val items = info.relatedItems.toMutableList()
        var next: Page? = info.nextPage
        while (Page.isValid(next) && items.size < MAX_TRACKS) {
            val page = PlaylistInfo.getMoreItems(ServiceList.YouTube, url, next)
            items += page.items
            next = page.nextPage.takeIf { page.items.isNotEmpty() }
        }
        // Sin repetidas: YouTube a veces lista dos veces la misma canción, y la pantalla del álbum usa el id de clave.
        val tracks = with(newPipe) { items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toRemote() } }
            .distinctBy { it.sourceId }
            .take(MAX_TRACKS)
        val artist = YouTubeCommon.cleanArtist(info.uploaderName.orEmpty()).ifBlank { tracks.firstOrNull()?.artist.orEmpty() }
        // La portada del álbum es la de sus canciones (la de la lista a veces es la del primer video).
        val artwork = tracks.firstOrNull()?.artworkUrl ?: info.thumbnails.best()
        val album = OnlineAlbum(url = url, title = albumTitle(info.name.orEmpty()), artist = artist, artworkUrl = artwork)
        OnlineAlbumDetail(album, tracks.map { it.copy(album = it.album.ifBlank { album.title }) })
    }

    private suspend fun enabled(): Boolean = newPipe.isEnabled(settings.get())

    private suspend inline fun <reified T : InfoItem> search(query: String, filter: String): List<T> = newPipe.blocking {
        val extractor = ServiceList.YouTube.getSearchExtractor(query, listOf(filter), "")
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<T>().take(MAX_RESULTS)
    }

    private fun List<Image>.best(): String? = YouTubeCommon.largerThumbnail(maxByOrNull { it.height }?.url)

    internal companion object {
        private const val MAX_RESULTS = 12

        /** La página de un álbum se llama "Album – Nectar" (o "Single – …", "EP – …"): queda solo el nombre. */
        private val KIND_PREFIX = Regex("""^(Album|Álbum|Single|Sencillo|EP)\s*[–—-]\s*""", RegexOption.IGNORE_CASE)

        fun albumTitle(name: String): String = name.replace(KIND_PREFIX, "").ifBlank { name }
        private const val MAX_TRACKS = 200
    }
}
