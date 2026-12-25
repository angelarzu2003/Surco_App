package dev.angel.sonora.feature.video

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.domain.model.VideoLinks
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.engine.video.VideoPlaybackService
import dev.angel.sonora.engine.video.download.DownloadOption
import dev.angel.sonora.feature.video.R
import kotlinx.coroutines.delay

/**
 * Búsqueda o video abierto. Pantalla completa: al girar el teléfono, o con el botón del reproductor (que gira la
 * pantalla; en videos verticales solo ocupa toda la pantalla sin girar).
 */
@Composable
internal fun VideoScreen(
    viewModel: VideoViewModel,
    searchViewModel: VideoSearchViewModel,
    downloadedViewModel: DownloadedVideosViewModel,
    /** Se ve "Videos descargados" en vez de la búsqueda. */
    showDownloaded: Boolean,
    onShowDownloaded: (Boolean) -> Unit,
    inPictureInPicture: Boolean,
    onFinish: () -> Unit,
    onSystemBarsHidden: (Boolean) -> Unit,
    onRequestLandscape: () -> Unit,
    onRequestPortrait: () -> Unit,
    onFloatingWindow: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val search by searchViewModel.state.collectAsStateWithLifecycle()
    val watched by searchViewModel.watched.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val size = rememberVideoSize(viewModel.player)
    val vertical = size.height > size.width
    var verticalFullscreen by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(VideoSheet.NONE) }
    val casting by viewModel.casting.collectAsStateWithLifecycle()
    // Abierto desde la lista (búsqueda, historial, relacionados): atrás vuelve a ella. Desde un enlace: cierra.
    var cameFromList by rememberSaveable { mutableStateOf(false) }
    val opened = state.opened != null
    val fullscreen = opened && (landscape || verticalFullscreen)
    if (opened) LightBarIcons(navigation = fullscreen)

    LaunchedEffect(fullscreen) { onSystemBarsHidden(fullscreen) }
    LaunchedEffect(state.opened) { verticalFullscreen = false }
    // "Seguir sonando con la pantalla apagada": el servicio se inicia mientras la pantalla se ve (Android no deja
    // iniciarlo después, ya en segundo plano).
    LaunchedEffect(state.backgroundAudio, opened) {
        if (state.backgroundAudio && opened) VideoPlaybackService.start(context) else VideoPlaybackService.stop(context)
    }
    val toggleFullscreen: () -> Unit = {
        when {
            vertical -> verticalFullscreen = !verticalFullscreen
            landscape -> onRequestPortrait()
            else -> onRequestLandscape()
        }
    }
    val exitFullscreen: () -> Unit = { if (verticalFullscreen) verticalFullscreen = false else onRequestPortrait() }
    BackHandler(enabled = fullscreen, onBack = exitFullscreen)
    BackHandler(enabled = opened && !fullscreen) { if (cameFromList) viewModel.close() else onFinish() }
    // En la búsqueda, atrás vuelve a Sonora (la pantalla de videos tiene su propia tarea).
    BackHandler(enabled = !opened) { if (showDownloaded) onShowDownloaded(false) else onFinish() }
    val openFromList: (String) -> Unit = { id ->
        cameFromList = true
        viewModel.open(id)
    }

    val openDownloaded: (DownloadedVideo) -> Unit = { video ->
        cameFromList = true
        viewModel.openDownloaded(video)
    }

    val qualityLabel = qualityLabel(state)
    val noticeText = state.notice?.let { noticeText(it) }
    val markers = remember(state.segments) { state.segments.map { it.startMs }.toLongArray() }
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(NOTICE_MS)
            viewModel.dismissNotice()
        }
    }
    val openOptions: (() -> Unit)? = if (state.qualities.isNotEmpty()) ({ sheet = VideoSheet.OPTIONS }) else null
    // Para ver el progreso de la descarga hace falta permiso de notificaciones (Android 13+): se pide al descargar.
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val download: (DownloadOption) -> Unit = { option ->
        sheet = VideoSheet.NONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.download(option)
    }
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
                    onQuality = openOptions,
                    onFloatingWindow = onFloatingWindow,
                    notice = noticeText,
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
                        onQuality = openOptions,
                        onFloatingWindow = onFloatingWindow,
                        notice = noticeText,
                        markers = markers,
                    )
                }
                val local = state.downloaded
                if (local != null) {
                    DownloadedPane(local, state.failed, downloadedViewModel, openDownloaded)
                    return@Column
                }
                VideoDetailsPane(
                    state = state,
                    actions = DetailsActions(
                        qualityLabel = qualityLabel,
                        onQuality = openOptions,
                        onRetry = viewModel::retry,
                        onOpen = openFromList,
                        onSearch = viewModel::close,
                        onSeek = viewModel::seekTo,
                        onDownload = { sheet = VideoSheet.DOWNLOAD },
                        onCast = {
                            if (casting == null) viewModel.searchCast()
                            sheet = VideoSheet.CAST
                        },
                        casting = casting != null,
                        onFloatingWindow = onFloatingWindow,
                    ),
                )
            }

            showDownloaded -> {
                val videos by downloadedViewModel.videos.collectAsStateWithLifecycle()
                DownloadedVideosScreen(videos, openDownloaded, downloadedViewModel::delete, onBack = { onShowDownloaded(false) })
            }

            else -> VideoSearch(
                state = search,
                watched = watched,
                onQueryChange = searchViewModel::setQuery,
                // Un enlace abre el video directamente; un nombre busca.
                onSearch = { VideoLinks.videoId(search.query)?.let(openFromList) ?: searchViewModel.search() },
                onLoadMore = searchViewModel::loadMore,
                onOpen = openFromList,
                onRemove = searchViewModel::removeFromHistory,
                onClearHistory = searchViewModel::clearHistory,
                onBack = onFinish,
                onDownloaded = { onShowDownloaded(true) },
            )
        }
    }
    VideoSheets(sheet, state, viewModel, onDownload = download, onClose = { sheet = VideoSheet.NONE })
}

/** La hoja abierta sobre el video: calidad y opciones, descargar o transmitir. */
@Composable
private fun VideoSheets(
    sheet: VideoSheet,
    state: VideoUiState,
    viewModel: VideoViewModel,
    onDownload: (DownloadOption) -> Unit,
    onClose: () -> Unit,
) {
    val castDevices by viewModel.castDevices.collectAsStateWithLifecycle()
    val casting by viewModel.casting.collectAsStateWithLifecycle()
    when (sheet) {
        VideoSheet.OPTIONS -> QualitySheet(
            state = state,
            onChoose = {
                onClose()
                viewModel.choose(it)
            },
            onChooseAudio = {
                onClose()
                viewModel.choose(if (state.auto) null else state.quality, it)
            },
            onBackgroundAudio = viewModel::setBackgroundAudio,
            onDismiss = onClose,
        )

        VideoSheet.DOWNLOAD -> state.details?.let { details ->
            DownloadSheet(
                details = details,
                listening = state.audio,
                onDownload = onDownload,
                onDismiss = onClose,
            )
        }

        VideoSheet.CAST -> CastVideoSheet(
            devices = castDevices,
            casting = casting,
            onSearch = viewModel::searchCast,
            onCast = { device -> if (!viewModel.castTo(device)) onClose() },
            onToggle = viewModel::toggleCast,
            onSeek = viewModel::seekCast,
            onStop = {
                viewModel.stopCast()
                onClose()
            },
            onDismiss = onClose,
        )

        VideoSheet.NONE -> Unit
    }
}

/** Debajo de un video descargado: su nombre y los demás. */
@Composable
private fun DownloadedPane(
    video: DownloadedVideo,
    failed: Boolean,
    viewModel: DownloadedVideosViewModel,
    onOpen: (DownloadedVideo) -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    Text(
        if (failed) stringResource(R.string.videos_failed) else video.title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(Dimens.ScreenPadding),
    )
    DownloadedVideoList(videos.orEmpty().filterNot { it.uri == video.uri }, onOpen, viewModel::delete)
}

private enum class VideoSheet { NONE, OPTIONS, DOWNLOAD, CAST }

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
private fun noticeText(notice: VideoNotice): String = when (notice) {
    is VideoNotice.Skipped -> stringResource(
        when (notice.category) {
            SkipCategory.SPONSOR -> R.string.videos_skipped_sponsor
            SkipCategory.SELF_PROMO -> R.string.videos_skipped_selfpromo
            SkipCategory.INTERACTION -> R.string.videos_skipped_interaction
        },
    )

    is VideoNotice.Resumed -> stringResource(R.string.videos_resumed, formatDuration(notice.positionMs))

    is VideoNotice.DownloadStarted -> stringResource(R.string.videos_download_started)
}

private const val WIDE_RATIO = 16f / 9f
private const val NOTICE_MS = 3_000L
