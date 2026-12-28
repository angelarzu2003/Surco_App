package dev.angel.sonora.feature.video

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.OrientationEventListener
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.ui.theme.SonoraTheme
import dev.angel.sonora.core.ui.theme.isAppInDarkTheme
import java.lang.ref.WeakReference
import javax.inject.Inject

/**
 * El video en grande. Pantalla propia: gira sin recrearse, oculta las barras del sistema en pantalla completa y, si se sale
 * de la app con un video sonando, sigue en una ventana flotante. Atrás lo deja en chiquito dentro de Surco ([MiniVideo]).
 */
@AndroidEntryPoint
class VideoActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository

    @Inject lateinit var session: VideoSession

    private val downloadedViewModel: DownloadedVideosViewModel by viewModels()
    private var inPictureInPicture by mutableStateOf(false)

    /** Los botones de la ventana flotante (✕ y pausa): llegan como avisos, dentro de la app. */
    private val floatingActions = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_CLOSE -> closeFloating()
                ACTION_TOGGLE -> if (session.player.isPlaying) session.player.pause() else session.player.play()
            }
        }
    }

    /** Con Android 12+ la ventana flotante entra sola al salir (más fiable que esperar el aviso de "saliste"). */
    private val autoFloating = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = updateFloatingParams()

        override fun onVideoSizeChanged(videoSize: VideoSize) = updateFloatingParams()
    }

    /** Al salir de pantalla completa se fija vertical; cuando el teléfono vuelve a estar vertical, se suelta. */
    private val orientationWatcher by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees != ORIENTATION_UNKNOWN && (degrees < UPRIGHT_MARGIN || degrees > FULL_TURN - UPRIGHT_MARGIN)) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    disable()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        enableEdgeToEdge()
        if (savedInstanceState == null) read(intent)
        ContextCompat.registerReceiver(
            this,
            floatingActions,
            IntentFilter().apply {
                addAction(ACTION_CLOSE)
                addAction(ACTION_TOGGLE)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
            val dark = isAppInDarkTheme(settings)
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            val video by session.state.collectAsStateWithLifecycle()
            LaunchedEffect(video.audioOnly) { updateFloatingParams() }
            SonoraTheme(settings) {
                VideoScreen(
                    session = session,
                    downloadedViewModel = downloadedViewModel,
                    inPictureInPicture = inPictureInPicture,
                    onMinimize = ::minimize,
                    onFinish = ::leaveToSonora,
                    onSystemBarsHidden = ::setSystemBarsHidden,
                    onRequestLandscape = ::requestLandscape,
                    onRequestPortrait = ::requestPortrait,
                    onFloatingWindow = ::enterFloatingWindow,
                )
            }
        }
        session.player.addListener(autoFloating)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(intent)
    }

    /** Con un id se abre ese video; sin él, se ve el que ya estaba (el chiquito, la notificación). */
    private fun read(intent: Intent) {
        intent.getStringExtra(EXTRA_VIDEO_ID)?.let(session::open)
    }

    /** La ✕ de la ventana flotante: se detiene y se quita, sin volver a abrir la app. */
    private fun closeFloating() {
        session.close()
        finish()
    }

    /** Botón de inicio o cambiar de app con un video sonando: ventana flotante (antes de Android 12). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && canFloat) enterFloatingWindow()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPictureInPicture = isInPictureInPictureMode
        // Se cerró la ventana flotante con la ✕ (la pantalla ya estaba detenida): el video se quita.
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) closeFloating()
    }

    override fun onStart() {
        super.onStart()
        session.shown()
        // Desde el chiquito ya venía sonando: el reproductor no avisa de nada nuevo.
        updateFloatingParams()
    }

    override fun onStop() {
        super.onStop()
        when {
            isInPictureInPictureMode -> session.saveProgress()

            // Pantalla apagada u otra app. Si ya se dejó en chiquito, sigue igual en Surco.
            session.onScreen.value -> session.left()
        }
    }

    override fun onDestroy() {
        orientationWatcher.disable()
        unregisterReceiver(floatingActions)
        session.player.removeListener(autoFloating)
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    /**
     * La ventana flotante vive en su propia tarea: para volver a verla grande se trae esa tarea al frente (abrir otra
     * pantalla de videos crearía una segunda que compartiría el mismo reproductor).
     */
    private fun showFromFloating(videoId: String?) {
        videoId?.let(session::open)
        // Abrirla desde su propia tarea (la flotante): Android la encuentra ahí y la vuelve a pantalla completa.
        startActivity(
            Intent(this, VideoActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    /** Atrás o el botón ⌄: el video sigue en chiquito dentro de Surco. */
    private fun minimize() {
        session.minimize()
        // Si no, Android la pasa sola a la ventana flotante al salir.
        updateFloatingParams()
        leaveToSonora()
    }

    /**
     * Salir de los videos: la pantalla vive en su propia tarea, así que atrás no lleva sola a Sonora. Se trae Sonora
     * al frente (donde estaba, como al tocar su ícono) y se cierra esta.
     */
    private fun leaveToSonora() {
        // Ya se está cerrando (la ✕ de la ventana flotante no debe abrir Surco).
        if (isFinishing) return
        packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
        }
        finish()
    }

    /** El cuadrito en una esquina: el video sigue mientras se usa otra app. También con el botón del reproductor. */
    private fun enterFloatingWindow() {
        // Es para ver el video: con "Solo audio" vuelve la imagen.
        if (session.state.value.audioOnly) session.setAudioOnly(false)
        runCatching { enterPictureInPictureMode(floatingParams()) }
    }

    /** Sin imagen no hay nada que ver en la ventana flotante: con "Solo audio" sigue sonando y ya. */
    private val canFloat: Boolean get() = session.player.isPlaying && !session.state.value.audioOnly && session.onScreen.value

    private fun updateFloatingParams() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { setPictureInPictureParams(floatingParams()) }
    }

    private fun floatingParams(): PictureInPictureParams {
        val size = session.player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) {
            Rational(size.width, size.height).coerceIn(MIN_RATIO, MAX_RATIO)
        } else {
            Rational(WIDE, TALL)
        }
        return PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .setActions(listOf(toggleAction(), closeAction()).takeLast(maxNumPictureInPictureActions.coerceAtLeast(1)))
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setCloseAction(closeAction())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setAutoEnterEnabled(canFloat)
                    setSeamlessResizeEnabled(true)
                }
            }
            .build()
    }

    private fun closeAction() = floatingAction(ACTION_CLOSE, R.drawable.ic_floating_close, R.string.videos_floating_close)

    private fun toggleAction() = if (session.player.isPlaying) {
        floatingAction(ACTION_TOGGLE, R.drawable.ic_floating_pause, R.string.videos_cast_pause)
    } else {
        floatingAction(ACTION_TOGGLE, R.drawable.ic_floating_play, R.string.videos_cast_play)
    }

    private fun floatingAction(action: String, icon: Int, label: Int): RemoteAction {
        val intent = PendingIntent.getBroadcast(this, 0, Intent(action).setPackage(packageName), PendingIntent.FLAG_IMMUTABLE)
        val text = getString(label)
        return RemoteAction(Icon.createWithResource(this, icon), text, text, intent)
    }

    private fun setSystemBarsHidden(hidden: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun requestLandscape() {
        orientationWatcher.disable()
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun requestPortrait() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (orientationWatcher.canDetectOrientation()) orientationWatcher.enable()
    }

    companion object {
        private const val EXTRA_VIDEO_ID = "video_id"
        private const val ACTION_CLOSE = "dev.angel.sonora.video.CLOSE_FLOATING"
        private const val ACTION_TOGGLE = "dev.angel.sonora.video.TOGGLE_FLOATING"
        private const val UPRIGHT_MARGIN = 25
        private const val FULL_TURN = 360
        private const val WIDE = 16
        private const val TALL = 9

        // Android no acepta ventanas flotantes más alargadas que 2.39:1.
        private val MIN_RATIO = Rational(100, 239)
        private val MAX_RATIO = Rational(239, 100)

        /** La pantalla de videos abierta (para traer de vuelta la ventana flotante y no abrir otra). */
        private var current: WeakReference<VideoActivity>? = null

        /** Hay un video en la ventana flotante: cerrar Sonora no debe detenerlo. */
        internal val isFloating: Boolean get() = current?.get()?.let { !it.isFinishing && it.isInPictureInPictureMode } == true

        /** Enseña en grande el video [videoId] (también un enlace compartido a Surco) o, sin él, el que ya está abierto. */
        fun open(context: Context, videoId: String? = null) {
            val floating = current?.get()?.takeIf { !it.isFinishing && it.isInPictureInPictureMode }
            if (floating != null) {
                floating.showFromFloating(videoId)
                return
            }
            // Si ya hay una pantalla de videos abierta se trae al frente (nunca dos apiladas: atrás no debe
            // llevar a una pantalla de videos vieja).
            val intent = Intent(context, VideoActivity::class.java)
                .putExtra(EXTRA_VIDEO_ID, videoId)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            if (context !is ComponentActivity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
}

private fun Rational.coerceIn(min: Rational, max: Rational): Rational = when {
    this < min -> min
    this > max -> max
    else -> this
}
