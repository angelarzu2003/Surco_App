package dev.angel.sonora.engine.streaming.download

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Cambios de formato que no se lograron (la canción sigue con su archivo anterior), para avisar en pantalla. */
@Singleton
class FormatChanges @Inject constructor() {
    private val titles = MutableSharedFlow<String>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Los títulos de las canciones. */
    val failures: SharedFlow<String> = titles.asSharedFlow()

    fun failed(title: String) {
        titles.tryEmit(title)
    }
}
