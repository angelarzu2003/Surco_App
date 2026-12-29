package dev.angel.sonora.feature.video

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.util.Size
import android.view.View
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.app.PictureInPictureUiStateCompat
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import androidx.core.view.isVisible
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import kotlin.math.roundToInt

/**
 * La ventana flotante del teléfono, igual para las dos pantallas donde se ve un video: la grande ([VideoActivity]) y Surco
 * con el video en chiquito ([MiniVideo]). Al salir de la app con un video que se está viendo entra sola, al momento, como
 * con el botón "Flotante"; trae pausa y ✕.
 */
internal class FloatingWindow(
    private val activity: ComponentActivity,
    private val session: VideoSession,
    /** El video se ve en esta pantalla y no en la otra. */
    private val showsHere: () -> Boolean,
    /** Se quitó con la ✕. */
    private val onClosed: () -> Unit,
) {
    private val player: Player get() = session.player
    private var attached = false

    /** Dónde está el video: de ahí se encoge, en vez de toda la pantalla. */
    private var place: Rect? = null
    private var hiddenDialogs: List<View> = emptyList()

    /** Se está encogiendo hacia la ventana flotante (Android 15+ avisa): los controles de la pantalla ya sobran. */
    var isShrinking by mutableStateOf(false)
        private set

    /** Los botones de la ventana llegan como avisos dentro de la app; los atiende la pantalla que está en ella. */
    private val buttons = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!activity.isInPictureInPictureMode) return
            when (intent.action) {
                ACTION_CLOSE -> onClosed()
                ACTION_TOGGLE -> player.toggle()
            }
        }
    }

    private val changes = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(*WATCHED_EVENTS)) update()
        }
    }

    /**
     * Desde Android 12 la ventana entra sola (ver [params]) y este aviso ya no llega. Antes, y en los teléfonos que no la
     * pasan solos, es la señal de que se salió de la app.
     */
    private val leaving = Runnable { if (canFloat) enter() }

    private val modes = Consumer<PictureInPictureModeChangedInfo> { info ->
        val floating = info.isInPictureInPictureMode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setDialogsHidden(floating)
        // Se cerró con la ✕ de Android: la pantalla ya estaba detenida. Al volver a verse grande, no.
        if (!floating && activity.lifecycle.currentState == Lifecycle.State.CREATED) onClosed()
    }

    private val shrinking = Consumer<PictureInPictureUiStateCompat> { isShrinking = it.isTransitioningToPip }

    /** Se arrepintió a medio camino: la pantalla sigue como estaba. */
    private val resumed = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) isShrinking = false }

    private val canFloat: Boolean get() = attached && showsHere() && session.isWatching

    fun attach() {
        attached = true
        ContextCompat.registerReceiver(
            activity,
            buttons,
            IntentFilter().apply {
                addAction(ACTION_CLOSE)
                addAction(ACTION_TOGGLE)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        player.addListener(changes)
        activity.addOnUserLeaveHintListener(leaving)
        activity.addOnPictureInPictureModeChangedListener(modes)
        activity.addOnPictureInPictureUiStateChangedListener(shrinking)
        activity.lifecycle.addObserver(resumed)
        update()
    }

    /** Aquí ya no hay video: salir de la app no abre la ventana y, si estaba abierta, no se queda vacía. */
    fun detach() {
        attached = false
        activity.unregisterReceiver(buttons)
        player.removeListener(changes)
        activity.removeOnUserLeaveHintListener(leaving)
        activity.removeOnPictureInPictureModeChangedListener(modes)
        activity.removeOnPictureInPictureUiStateChangedListener(shrinking)
        activity.lifecycle.removeObserver(resumed)
        update()
        if (activity.isInPictureInPictureMode && !activity.isFinishing && !activity.isChangingConfigurations) {
            activity.moveTaskToBack(true)
        }
    }

    /** Cambió algo que decide si flota al salir, o con qué forma y botones. */
    fun update() {
        runCatching { activity.setPictureInPictureParams(params()) }
    }

    /** Dónde quedó el video. En la ventana flotante no cuenta: al agrandarse vuelve a donde estaba. */
    fun moved(to: Rect) {
        if (to == place || to.isEmpty || activity.isInPictureInPictureMode) return
        place = to
        update()
    }

    /** Pasa a la ventana flotante ya. */
    fun enter() {
        runCatching { activity.enterPictureInPictureMode(params()) }
    }

    private fun params(): PictureInPictureParams {
        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            Rational(size.width, size.height).coerceIn(MIN_RATIO, MAX_RATIO)
        } else {
            Rational(WIDE, TALL)
        }
        val window = activity.window.decorView
        return PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .setSourceRectHint(place?.let { shrinkFrom(it, ratio, Size(window.width, window.height)) })
            .setActions(listOf(toggleAction(), closeAction()).takeLast(activity.maxNumPictureInPictureActions.coerceAtLeast(1)))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setCloseAction(closeAction())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(canFloat)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun closeAction() = action(ACTION_CLOSE, R.drawable.ic_floating_close, R.string.videos_floating_close)

    private fun toggleAction() = if (player.isUnderWay) {
        action(ACTION_TOGGLE, R.drawable.ic_floating_pause, R.string.videos_cast_pause)
    } else {
        action(ACTION_TOGGLE, R.drawable.ic_floating_play, R.string.videos_cast_play)
    }

    private fun action(name: String, icon: Int, label: Int): RemoteAction {
        val intent = PendingIntent.getBroadcast(
            activity,
            0,
            Intent(name).setPackage(activity.packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val text = activity.getString(label)
        return RemoteAction(Icon.createWithResource(activity, icon), text, text, intent)
    }

    /** Las hojas y los cuadros abiertos son ventanas aparte: saldrían encima del video. Al volver siguen donde estaban. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun setDialogsHidden(hidden: Boolean) {
        hiddenDialogs.forEach { it.isVisible = true }
        hiddenDialogs = if (hidden) {
            WindowInspector.getGlobalWindowViews()
                .filter { it !== activity.window.decorView && it.isVisible && it.context.belongsTo(activity) }
        } else {
            emptyList()
        }
        hiddenDialogs.forEach { it.isVisible = false }
    }

    private companion object {
        const val ACTION_CLOSE = "dev.angel.sonora.video.CLOSE_FLOATING"
        const val ACTION_TOGGLE = "dev.angel.sonora.video.TOGGLE_FLOATING"
        const val WIDE = 16
        const val TALL = 9

        // Android no acepta ventanas flotantes más alargadas que 2.39:1.
        val MIN_RATIO = Rational(100, 239)
        val MAX_RATIO = Rational(239, 100)

        val WATCHED_EVENTS = intArrayOf(
            Player.EVENT_PLAYBACK_STATE_CHANGED,
            Player.EVENT_PLAY_WHEN_READY_CHANGED,
            Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
            Player.EVENT_VIDEO_SIZE_CHANGED,
        )
    }
}

/** Pausa o sigue; si ya había terminado, empieza otra vez. */
@OptIn(UnstableApi::class)
internal fun Player.toggle() = Util.handlePlayPauseButtonAction(this)

/** Suena, o está cargando para sonar: ni en pausa, ni terminado, ni callado por una llamada. */
internal val Player.isUnderWay: Boolean
    get() = playWhenReady &&
        playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
        (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

/**
 * De dónde se encoge un video de forma [ratio] que está en [area]: de su imagen, centrada y sin las franjas negras. Si es más
 * chica que la ventana flotante, Android no la usa y enseña el ícono de la app mientras se mueve; entonces se toma también
 * un poco de lo que la rodea en la pantalla ([screen]).
 */
internal fun shrinkFrom(area: Rect, ratio: Rational, screen: Size): Rect {
    val shape = ratio.toFloat()
    val longest = minOf(screen.width, screen.height) * WINDOW_SHARE
    val width = maxOf(minOf(area.width().toFloat(), area.height() * shape), longest * minOf(shape, 1f))
    val height = width / shape
    val left = (area.exactCenterX() - width / 2).coerceAtMost(screen.width - width).coerceAtLeast(0f)
    val top = (area.exactCenterY() - height / 2).coerceAtMost(screen.height - height).coerceAtLeast(0f)
    return Rect(left.roundToInt(), top.roundToInt(), (left + width).roundToInt(), (top + height).roundToInt())
}

/** El lado largo de la ventana flotante mide de fábrica un poco menos que esto del lado corto de la pantalla (60 %, sin márgenes). */
private const val WINDOW_SHARE = 0.62f

/** Surco entero está en la ventana flotante del teléfono: solo cabe el video ([MiniVideo]). */
@Composable
fun rememberInFloatingWindow(): Boolean {
    val activity = LocalActivity.current as? ComponentActivity ?: return false
    var floating by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { floating = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return floating
}

/**
 * Atrás en Inicio también es salir de Surco: el video en chiquito sigue en la ventana flotante en vez de quedarse en pausa.
 * Va antes que las pantallas de la app, para que ese Atrás solo llegue aquí cuando ninguna lo usa.
 */
@Composable
fun FloatOnBack(viewModel: VideoSessionViewModel = hiltViewModel()) {
    val activity = LocalActivity.current ?: return
    val session = viewModel.session
    val state by session.state.collectAsStateWithLifecycle()
    val onScreen by session.onScreen.collectAsStateWithLifecycle()
    BackHandler(enabled = state.opened != null && !onScreen) {
        // Con la forma y los botones que ya le dio [FloatingWindow].
        val same = PictureInPictureParams.Builder().build()
        val floats = session.isWatching && runCatching { activity.enterPictureInPictureMode(same) }.getOrDefault(false)
        if (!floats) activity.moveTaskToBack(true)
    }
}

private tailrec fun Context.belongsTo(activity: ComponentActivity): Boolean = when (this) {
    activity -> true
    is ContextWrapper -> baseContext.belongsTo(activity)
    else -> false
}

private fun Rational.coerceIn(min: Rational, max: Rational): Rational = when {
    this < min -> min
    this > max -> max
    else -> this
}
