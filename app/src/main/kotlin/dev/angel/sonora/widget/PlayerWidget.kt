package dev.angel.sonora.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.MainActivity
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.engine.playback.PlaybackButtonReceiver
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Widget de la pantalla de inicio: portada, título, artista y anterior / reproducir / siguiente. Los botones llegan a
 * este mismo receptor y se pasan al reproductor; tocar el resto abre la app. Lo dibuja [PlayerWidgetUpdater]. Con Surco
 * cerrado, ▶ retoma la última cola sin abrirla (antes siempre la abría); solo la abre si no hay nada que retomar.
 *
 * El reproductor se pide solo al tocar un botón ([Lazy]): crearlo conecta y arranca el servicio de reproducción. Antes
 * cada aviso del sistema al widget (y cada arranque de la app con un widget puesto) despertaba al servicio aunque no
 * sonara nada, y aparecía una tarjeta de música de más (con la Sonora vieja instalada, la suya debajo de la de Surco).
 */
@AndroidEntryPoint
class PlayerWidget : AppWidgetProvider() {

    @Inject lateinit var player: Lazy<PlaybackController>

    @Inject lateinit var updater: PlayerWidgetUpdater

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updater.refresh()

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = updater.refresh()

    override fun onDisabled(context: Context) = updater.stop()

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action !in BUTTONS) return
        val controller = player.get()
        when (intent.action) {
            ACTION_PLAY -> when {
                controller.state.value.queue.isNotEmpty() -> controller.togglePlayPause()
                !PlaybackButtonReceiver.playLast(context) -> openApp(context)
            }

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
        private val BUTTONS = setOf(ACTION_PLAY, ACTION_NEXT, ACTION_PREVIOUS)
    }
}

/**
 * Mantiene los widgets al día: escucha al reproductor (canción, portada, pausa) y los vuelve a dibujar cuando algo
 * cambia. Solo corre si hay algún widget en la pantalla de inicio y la app ya usa el reproductor (se abrió o se tocó un
 * botón del widget): mientras tanto dibuja lo último que mostró, sin conectarse.
 *
 * Con dos filas de alto usa el diseño grande (portada, título en dos líneas y los controles abajo); con una, la fila
 * de siempre. En Android 12 o más el sistema elige entre los dos según el tamaño; antes, se mira el alto de cada uno.
 */
@Singleton
class PlayerWidgetUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val player: Lazy<PlaybackController>,
) {
    private var last = Shown(null, null, null, playing = false)

    /** La app ya usa el reproductor: un widget que se ponga después también lo sigue (antes quedaba en "Nada sonando"). */
    private var wanted = false

    private val scope = backgroundScope(Dispatchers.Main.immediate)
    private var job: Job? = null
    private var artwork: Pair<String, Bitmap?>? = null

    fun start() {
        wanted = true
        if (job?.isActive == true || widgetIds().isEmpty()) return
        job = scope.launch {
            player.get().state
                .map { Shown.of(it) }
                .distinctUntilChanged()
                .collect { shown ->
                    if (shown.artworkUri != artwork?.first) artwork = shown.artworkUri?.let { it to loadArtwork(it) }
                    render(shown)
                }
        }
    }

    /** Se puso o cambió de tamaño un widget: lo dibuja y, si la app ya usa el reproductor, lo sigue. */
    fun refresh() {
        render()
        if (wanted) start()
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Sin [shown], lo último que se mostró (no se conecta al reproductor solo para dibujar). */
    fun render(shown: Shown = last) {
        last = shown
        val ids = widgetIds()
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bySize = mapOf(
                SizeF(MIN_WIDTH_DP, ONE_ROW_DP) to views(R.layout.widget_player, shown),
                SizeF(MIN_WIDTH_DP, TWO_ROWS_DP) to views(R.layout.widget_player_large, shown),
            )
            manager.updateAppWidget(ids, RemoteViews(bySize))
        } else {
            ids.forEach { id ->
                val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                val layout = if (height >= TWO_ROWS_DP) R.layout.widget_player_large else R.layout.widget_player
                manager.updateAppWidget(id, views(layout, shown))
            }
        }
    }

    private fun views(@LayoutRes layout: Int, shown: Shown) = RemoteViews(context.packageName, layout).apply {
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
            fun of(state: PlaybackState) = Shown(state.current?.title, state.current?.artist, state.current?.artworkUri, state.showsPause)
        }
    }

    private companion object {
        const val ARTWORK_PX = 192
        const val MIN_WIDTH_DP = 180f
        const val ONE_ROW_DP = 40f

        /** Desde este alto (dp) cabe el diseño de dos filas: una celda mide unos 100 dp. */
        const val TWO_ROWS_DP = 120f
    }
}
