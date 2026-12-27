package dev.angel.sonora.core.data.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.data.library.AcoustIdSoundRecognition
import dev.angel.sonora.core.data.library.AndroidFileNameReader
import dev.angel.sonora.core.data.library.AndroidSongPictures
import dev.angel.sonora.core.data.library.ArtworkScheduler
import dev.angel.sonora.core.data.library.DefaultArtworkFixer
import dev.angel.sonora.core.data.library.EmbeddedArtworkProbe
import dev.angel.sonora.core.data.library.FileArtistGenreStore
import dev.angel.sonora.core.data.library.FileNameReader
import dev.angel.sonora.core.data.library.FileOriginalNames
import dev.angel.sonora.core.data.library.OverrideTrackEditor
import dev.angel.sonora.core.data.library.RetrieverArtworkProbe
import dev.angel.sonora.core.data.library.SongPictures
import dev.angel.sonora.core.data.library.SoundRecognition
import dev.angel.sonora.core.data.library.WorkManagerArtworkScheduler
import dev.angel.sonora.core.domain.repository.ArtistGenreStore
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.OriginalNames
import dev.angel.sonora.core.domain.repository.TrackEditor

/** Las portadas de la música del teléfono y "Buscar carátulas de todas las canciones" (ADR 0014). */
@Module
@InstallIn(SingletonComponent::class)
abstract class ArtworkModule {
    @Binds
    abstract fun bindArtworkFixer(impl: DefaultArtworkFixer): ArtworkFixer

    @Binds
    abstract fun bindEmbeddedArtworkProbe(impl: RetrieverArtworkProbe): EmbeddedArtworkProbe

    @Binds
    abstract fun bindSongPictures(impl: AndroidSongPictures): SongPictures

    @Binds
    abstract fun bindArtworkScheduler(impl: WorkManagerArtworkScheduler): ArtworkScheduler

    @Binds
    abstract fun bindSoundRecognition(impl: AcoustIdSoundRecognition): SoundRecognition

    @Binds
    abstract fun bindTrackEditor(impl: OverrideTrackEditor): TrackEditor

    @Binds
    abstract fun bindOriginalNames(impl: FileOriginalNames): OriginalNames

    @Binds
    abstract fun bindFileNameReader(impl: AndroidFileNameReader): FileNameReader

    /** El género de cada artista para la música sin etiqueta. */
    @Binds
    abstract fun bindArtistGenreStore(impl: FileArtistGenreStore): ArtistGenreStore
}
