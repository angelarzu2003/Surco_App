package dev.angel.sonora.engine.youtube

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.domain.repository.SongFinder
import dev.angel.sonora.core.domain.repository.VideoSource
import dev.angel.sonora.core.domain.streaming.OnlineBrowser
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.domain.streaming.YouTubeStreamHeaders

@Module
@InstallIn(SingletonComponent::class)
abstract class YouTubeModule {
    @Binds
    @IntoSet
    abstract fun newPipe(impl: NewPipeProvider): SourceProvider

    /** Listas de YouTube Music y Spotify desde su enlace. */
    @Binds
    @IntoSet
    abstract fun linkReader(impl: LinkPlaylistReader): PlaylistLinkReader

    /** Listas compartidas desde otro Surco (texto con un enlace por canción). */
    @Binds
    @IntoSet
    abstract fun sharedListReader(impl: SharedListReader): PlaylistLinkReader

    /** Encontrar canciones de otras apps al importar su exportación (Takeout, Spotify). */
    @Binds
    abstract fun songFinder(impl: LinkPlaylistReader): SongFinder

    /** Videos de YouTube (función oculta). */
    @Binds
    abstract fun videos(impl: NewPipeVideoSource): VideoSource

    /** Álbumes y artistas de YouTube Music en la búsqueda. */
    @Binds
    abstract fun browser(impl: YouTubeMusicBrowser): OnlineBrowser

    /** Cabeceras por URL para el reproductor y las descargas de videos. */
    @Binds
    abstract fun streamHeaders(impl: NewPipeStreamHeaders): YouTubeStreamHeaders
}
