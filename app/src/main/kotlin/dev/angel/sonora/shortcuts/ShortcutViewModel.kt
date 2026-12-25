package dev.angel.sonora.shortcuts

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.engine.playback.PlaybackButtonReceiver
import dev.angel.sonora.ui.AppLinks
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Lo que suena desde un acceso del icono: toda la biblioteca en aleatorio o la última cola. */
@HiltViewModel
class ShortcutViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val controller: PlaybackController,
) : ViewModel(screenScope()) {

    /** false si la biblioteca está vacía. */
    suspend fun shuffle(): Boolean {
        val all = library.observeTracks(TrackFilter.All).first()
        if (all.isNotEmpty()) controller.play(all, shuffle = true)
        return all.isNotEmpty()
    }

    /** false si todavía no hay una cola que retomar. Si ya suena algo, sigue sonando. */
    fun resume(): Boolean = PlaybackButtonReceiver.playLast(context)
}

@Composable
internal fun ShortcutHandler(
    shortcut: AppShortcut?,
    links: AppLinks,
    onHandled: () -> Unit,
    viewModel: ShortcutViewModel = hiltViewModel(),
) {
    val messenger = LocalMessenger.current
    val emptyLibrary = stringResource(R.string.shortcut_shuffle_empty)
    val nothingToResume = stringResource(R.string.shortcut_resume_empty)
    LaunchedEffect(shortcut) {
        when (shortcut) {
            AppShortcut.SEARCH -> links.search()
            AppShortcut.LIKED -> links.liked()
            AppShortcut.SHUFFLE -> if (!viewModel.shuffle()) messenger.show(emptyLibrary)
            AppShortcut.RESUME -> if (!viewModel.resume()) messenger.show(nothingToResume)
            null -> return@LaunchedEffect
        }
        onHandled()
    }
}
