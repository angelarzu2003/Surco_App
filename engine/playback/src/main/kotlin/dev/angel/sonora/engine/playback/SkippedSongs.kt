package dev.angel.sonora.engine.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import dev.angel.sonora.core.domain.playback.SkippedSong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Las canciones que el servicio se saltó porque no abrieron, para que la pantalla lo diga. */
@Singleton
class SkippedSongs @Inject constructor() {
    private val songs = MutableSharedFlow<SkippedSong>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val all: SharedFlow<SkippedSong> = songs.asSharedFlow()

    fun add(item: MediaItem, error: PlaybackException) {
        val title = item.mediaMetadata.title?.toString().orEmpty()
        if (title.isBlank()) return
        songs.tryEmit(SkippedSong(title, fileMissing = error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND))
    }
}
