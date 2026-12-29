package dev.angel.sonora.feature.video

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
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
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.model.SkipCategory
import dev.angel.sonora.core.ui.format.formatDuration
import dev.angel.sonora.core.ui.glass.LightBarIcons
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.engine.video.VideoPlaybackService
import dev.angel.sonora.engine.video.download.DownloadOption
import dev.angel.sonora.feature.video.R
import kotlinx.coroutines.delay

/**
 * El video abierto, en grande. Pantalla completa: al girar el teléfono, o con el botón del reproductor (que gira la
 * pantalla; en videos verticales solo ocupa toda la pantalla sin girar).
 */
@Composable
internal fun VideoScreen(
    session: VideoSession,
    downloadedViewModel: DownloadedVideosViewModel,
    inPictureInPicture: Boolean,
    /** Se está encogiendo hacia la ventana flotante: los controles ya sobran. */
    shrinking: Boolean,
    /** Sigue en chiquito dentro de Surco. */
    onMinimize: () -> Unit,
    onFinish: () -> Unit,
    onSystemBarsHidden: (Boolean) -> Unit,
    onRequestLandscape: () -> Unit,
    onRequestPortrait: () -> Unit,
    onFloatingWindow: () -> Unit,
    /** Dónde quedó el video en la pantalla. */
    onVideoPlaced: (Rect) -> Unit,
) {
    val state by session.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val size = rememberVideoSize(session.player)
    val vertical = size.height > size.width
    var verticalFullscreen by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf(VideoSheet.NONE) }
    val casting by session.caster.casting.collectAsStateWithLifecycle()
    val opened = state.opened != null
    // La ventana flotante es más ancha que alta, pero ahí no hay barras del teléfono que quitar.
    val fullscreen = opened && !inPictureInPicture && (landscape || verticalFullscreen)
    if (opened) LightBarIcons(navigation = fullscreen)

    // Se cerró desde otro lado, o Android cerró la app y la rehízo sin el video: no hay nada que enseñar.
    LaunchedEffect(opened) { if (!opened) onFinish() }
    LaunchedEffect(fullscreen) { onSystemBarsHidden(fullscreen) }
    LaunchedEffect(state.opened) { verticalFullscreen = false }
    // "Seguir sonando con la pantalla apagada": el servicio se inicia mientras la pantalla se ve (Android no deja
    // iniciarlo después, ya en segundo plano).
    LaunchedEffect(state.keepsSounding, opened) {
        if (state.keepsSounding && opened) VideoPlaybackService.start(context) else VideoPlaybackService.stop(context)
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
    val leave: () -> Unit = {
        if (state.canMinimize) {
            onMinimize()
        } else {
            session.close()
            onFinish()
        }
    }
    BackHandler(enabled = !fullscreen, onBack = leave)

    val qualityLabel = qualityLabel(state)
    val noticeText = state.notice?.let { noticeText(it) }
    val markers = remember(state.segments) { state.segments.map { it.startMs }.toLongArray() }
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(NOTICE_MS)
            session.dismissNotice()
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
        session.download(option)
    }
    val still = rememberStill(state)
    val placed = Modifier.onGloballyPositioned { onVideoPlaced(it.boundsInWindow().roundToIntRect().toAndroidRect()) }
    val actions = DetailsActions(
        qualityLabel = qualityLabel,
        onQuality = openOptions,
        onRetry = session::retry,
        onOpen = session::open,
        onAudioOnly = { session.setAudioOnly(!state.audioOnly) },
        onSeek = session::seekTo,
        onDownload = { sheet = VideoSheet.DOWNLOAD },
        onCast = {
            if (casting == null) session.caster.search()
            sheet = VideoSheet.CAST
        },
        casting = casting != null,
        onFloatingWindow = onFloatingWindow,
    )
    // El video siempre en la misma vista, llene la ventana o no: con una para cada caso parpadeaba en negro al cambiar.
    val alone = fullscreen || inPictureInPicture
    Surface(color = if (alone) Color.Black else MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column {
            // Aparte, no como margen del video: al quitarlo, Compose seguía tocando los controles donde estaban antes.
            if (!alone) Spacer(Modifier.fillMaxWidth().background(Color.Black).windowInsetsTopHeight(WindowInsets.statusBars))
            VideoSurface(
                player = session.player,
                modifier = if (alone) placed.fillMaxSize() else placed.fillMaxWidth().aspectRatio(WIDE_RATIO),
                controls = !inPictureInPicture && !shrinking,
                fullscreen = fullscreen,
                still = still,
                onMinimize = leave.takeUnless { fullscreen },
                onToggleFullscreen = toggleFullscreen,
                title = state.details?.title,
                onBack = exitFullscreen.takeIf { fullscreen },
                qualityLabel = qualityLabel,
                onQuality = openOptions,
                onFloatingWindow = onFloatingWindow,
                notice = noticeText,
                markers = markers,
            )
            val local = state.downloaded
            when {
                alone -> Unit
                local == null -> VideoDetailsPane(state, actions)
                else -> DownloadedPane(local, state, actions, downloadedViewModel, session::openDownloaded)
            }
        }
    }
    VideoSheets(sheet, state, session, onDownload = download, onClose = { sheet = VideoSheet.NONE })
}

/** La hoja abierta sobre el video: calidad y opciones, descargar o transmitir. */
@Composable
private fun VideoSheets(
    sheet: VideoSheet,
    state: VideoUiState,
    session: VideoSession,
    onDownload: (DownloadOption) -> Unit,
    onClose: () -> Unit,
) {
    val castDevices by session.caster.devices.collectAsStateWithLifecycle()
    val casting by session.caster.casting.collectAsStateWithLifecycle()
    when (sheet) {
        VideoSheet.OPTIONS -> QualitySheet(
            state = state,
            onChoose = {
                onClose()
                session.choose(it)
            },
            onChooseAudio = {
                onClose()
                session.choose(if (state.auto) null else state.quality, it)
            },
            onBackgroundAudio = session::setBackgroundAudio,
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
            onSearch = session.caster::search,
            onCast = { device -> if (!session.caster.castTo(device, state.details)) onClose() },
            onToggle = session.caster::toggle,
            onSeek = session.caster::seek,
            onStop = {
                session.caster.stop()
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
    state: VideoUiState,
    actions: DetailsActions,
    viewModel: DownloadedVideosViewModel,
    onOpen: (DownloadedVideo) -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    Text(
        if (state.failed) stringResource(R.string.videos_failed) else video.title,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(Dimens.ScreenPadding),
    )
    ActionsRow(state, actions, Modifier.padding(bottom = 12.dp))
    DownloadedVideoList(videos.orEmpty().filterNot { it.uri == video.uri }, onOpen, viewModel::delete)
}

private enum class VideoSheet { NONE, OPTIONS, DOWNLOAD, CAST }

/** Tamaño real del video (para saber si es vertical y para la ventana flotante). */
@Composable
internal fun rememberVideoSize(player: Player): VideoSize {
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
