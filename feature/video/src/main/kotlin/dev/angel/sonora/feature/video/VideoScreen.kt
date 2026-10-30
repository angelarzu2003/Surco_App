package dev.angel.sonora.feature.video

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import kotlinx.coroutines.delay
import dev.angel.sonora.core.domain.model.SkipCategory
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.ui.R

/**
 * Búsqueda o video abierto. Pantalla completa: al girar el teléfono, o con el botón del reproductor (que gira la
 * pantalla; en videos verticales solo ocupa toda la pantalla sin girar).
 */
@Composable
internal fun VideoScreen(
    viewModel: VideoViewModel,
    inPictureInPicture: Boolean,
    onFinish: () -> Unit,
    onSystemBarsHidden: (Boolean) -> Unit,
    onRequestLandscape: () -> Unit,
    onRequestPortrait: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val size = rememberVideoSize(viewModel.player)
    val vertical = size.height > size.width
    var verticalFullscreen by rememberSaveable { mutableStateOf(false) }
    var choosingQuality by rememberSaveable { mutableStateOf(false) }
    val opened = state.opened != null
    val fullscreen = opened && (landscape || verticalFullscreen)

    LaunchedEffect(fullscreen) { onSystemBarsHidden(fullscreen) }
    LaunchedEffect(state.opened) { verticalFullscreen = false }
    val toggleFullscreen: () -> Unit = {
        when {
            vertical -> verticalFullscreen = !verticalFullscreen
            landscape -> onRequestPortrait()
            else -> onRequestLandscape()
        }
    }
    val exitFullscreen: () -> Unit = { if (verticalFullscreen) verticalFullscreen = false else onRequestPortrait() }
    BackHandler(enabled = fullscreen, onBack = exitFullscreen)
    // Si se abrió directo en un video (enlace compartido), atrás cierra; si venía de buscar, vuelve a la lista.
    BackHandler(enabled = opened && !fullscreen) { if (state.results.isEmpty()) onFinish() else viewModel.close() }

    val qualityLabel = qualityLabel(state)
    val skipText = state.skipped?.let { skippedText(it.category) }
    val markers = remember(state.segments) { state.segments.map { it.startMs }.toLongArray() }
    LaunchedEffect(state.skipped) {
        if (state.skipped != null) {
            delay(SKIP_NOTICE_MS)
            viewModel.dismissSkipNotice()
        }
    }
    val openQuality: (() -> Unit)? = if (state.qualities.isNotEmpty()) ({ choosingQuality = true }) else null
    Surface(color = if (opened) Color.Black else MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        when {
            inPictureInPicture -> VideoSurface(viewModel.player, Modifier.fillMaxSize(), controls = false)

            fullscreen -> Box(Modifier.fillMaxSize().background(Color.Black)) {
                VideoSurface(
                    player = viewModel.player,
                    modifier = Modifier.fillMaxSize(),
                    fullscreen = true,
                    onToggleFullscreen = toggleFullscreen,
                    title = state.details?.title,
                    onBack = exitFullscreen,
                    qualityLabel = qualityLabel,
                    onQuality = openQuality,
                    notice = skipText,
                    markers = markers,
                )
            }

            opened -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Box(Modifier.background(Color.Black).statusBarsPadding()) {
                    VideoSurface(
                        player = viewModel.player,
                        modifier = Modifier.fillMaxWidth().aspectRatio(WIDE_RATIO),
                        onToggleFullscreen = toggleFullscreen,
                        qualityLabel = qualityLabel,
                        onQuality = openQuality,
                        notice = skipText,
                        markers = markers,
                    )
                }
                VideoDetailsPane(
                    state = state,
                    qualityLabel = qualityLabel,
                    onQuality = openQuality,
                    onRetry = viewModel::retry,
                    onOpen = viewModel::open,
                    onSearch = viewModel::close,
                )
            }

            else -> VideoSearch(
                state = state,
                onQueryChange = viewModel::setQuery,
                onSearch = viewModel::search,
                onOpen = viewModel::open,
                onBack = onFinish,
            )
        }
    }
    if (choosingQuality) {
        QualitySheet(
            state = state,
            onChoose = {
                choosingQuality = false
                viewModel.choose(it)
            },
            onChooseAudio = {
                choosingQuality = false
                viewModel.choose(if (state.auto) null else state.quality, it)
            },
            onDismiss = { choosingQuality = false },
        )
    }
}

/** Tamaño real del video (para saber si es vertical y para la ventana flotante). */
@Composable
private fun rememberVideoSize(player: Player): VideoSize {
    var size by remember { mutableStateOf(player.videoSize) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                size = videoSize
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    return size
}

@Composable
private fun skippedText(category: SkipCategory): String = stringResource(
    when (category) {
        SkipCategory.SPONSOR -> R.string.videos_skipped_sponsor
        SkipCategory.SELF_PROMO -> R.string.videos_skipped_selfpromo
        SkipCategory.INTERACTION -> R.string.videos_skipped_interaction
    },
)

private const val WIDE_RATIO = 16f / 9f
private const val SKIP_NOTICE_MS = 3_000L
