package dev.angel.sonora.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.MainActivity
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.playback.PlaybackController
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Widget de la pantalla de inicio: portada, título, artista y anterior / reproducir / siguiente. Los botones llegan a
 * este mismo receptor y se pasan al reproductor; tocar el resto abre la app. Lo dibuja [PlayerWidgetUpdater].
 */
@AndroidEntryPoint
class PlayerWidget : AppWidgetProvider() {

    @Inject lateinit var controller: PlaybackController

    @Inject lateinit var updater: PlayerWidgetUpdater

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updater.start()
        updater.render()
    }

    override fun onDisabled(context: Context) = updater.stop()

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY -> if (controller.state.value.queue.isEmpty()) openApp(context) else controller.togglePlayPause()
            ACTION_NEXT -> controller.skipNext()
            ACTION_PREVIOUS -> controller.skipPrevious()
            else -> return
        }
        updater.start()
    }

    private fun openApp(context: Context) {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    internal companion object {
        const val ACTION_PLAY = "dev.angel.sonora.widget.PLAY"
        const val ACTION_NEXT = "dev.angel.sonora.widget.NEXT"
        const val ACTION_PREVIOUS = "dev.angel.sonora.widget.PREVIOUS"
    }
}

/**
 * Mantiene los widgets al día: escucha al reproductor (canción, portada, pausa) y los vuelve a dibujar cuando algo
 * cambia. Solo corre si hay algún widget en la pantalla de inicio.
 */
@Singleton
class PlayerWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val controller: PlaybackController,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private var artwork: Pair<String, Bitmap?>? = null

    fun start() {
        if (job?.isActive == true || widgetIds().isEmpty()) return
        job = scope.launch {
            controller.state
                .map { Shown.of(it) }
                .distinctUntilChanged()
                .collect { shown ->
                    if (shown.artworkUri != artwork?.first) artwork = shown.artworkUri?.let { it to loadArtwork(it) }
                    render(shown)
                }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun render(shown: Shown = Shown.of(controller.state.value)) {
        val ids = widgetIds()
        if (ids.isEmpty()) return
        val views = RemoteViews(context.packageName, R.layout.widget_player).apply {
            setTextViewText(R.id.widget_title, shown.title ?: context.getString(R.string.widget_idle))
            setTextViewText(R.id.widget_artist, shown.artist.orEmpty())
            val bitmap = artwork?.takeIf { it.first == shown.artworkUri }?.second
            if (bitmap != null) {
                setImageViewBitmap(R.id.widget_artwork, bitmap)
            } else {
                setImageViewResource(R.id.widget_artwork, R.drawable.ic_launcher_foreground)
            }
            setImageViewResource(R.id.widget_play, if (shown.playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
            setOnClickPendingIntent(R.id.widget_play, action(PlayerWidget.ACTION_PLAY))
            setOnClickPendingIntent(R.id.widget_next, action(PlayerWidget.ACTION_NEXT))
            setOnClickPendingIntent(R.id.widget_previous, action(PlayerWidget.ACTION_PREVIOUS))
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
        }
        AppWidgetManager.getInstance(context).updateAppWidget(ids, views)
    }

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        name.hashCode(),
        Intent(context, PlayerWidget::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun widgetIds(): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))

    /** La portada pequeña (los widgets tienen un límite de memoria para las imágenes). */
    private suspend fun loadArtwork(uri: String): Bitmap? {
        val request = ImageRequest.Builder(context).data(uri).size(ARTWORK_PX).allowHardware(false).build()
        return SingletonImageLoader.get(context).execute(request).image?.toBitmap()
    }

    /** Lo que muestra el widget; si no cambia, no se vuelve a dibujar. */
    data class Shown(val title: String?, val artist: String?, val artworkUri: String?, val playing: Boolean) {
        companion object {
            fun of(state: PlaybackState) = Shown(state.current?.title, state.current?.artist, state.current?.artworkUri, state.isPlaying)
        }
    }

    private companion object {
        const val ARTWORK_PX = 192
    }
}
