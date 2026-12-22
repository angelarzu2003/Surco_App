package dev.angel.sonora.widget

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.MainActivity
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.playback.PlaybackController
import javax.inject.Inject

/** Ajuste rápido "Sonora": reproducir o pausar sin abrir la app; muestra qué suena. Sin cola, abre la app. */
@AndroidEntryPoint
class PlayPauseTileService : TileService() {

    @Inject lateinit var controller: PlaybackController

    override fun onStartListening() {
        val state = controller.state.value
        qsTile?.apply {
            label = getString(R.string.tile_play)
            subtitleIfSupported(state.current?.title)
            this.state = if (state.showsPause) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (controller.state.value.queue.isEmpty()) {
            openApp()
            return
        }
        controller.togglePlayPause()
        qsTile?.apply {
            state = if (state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
            updateTile()
        }
    }

    // Antes de Android 14 solo existe la versión con Intent; desde 14 se usa la de PendingIntent.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/** Ajuste rápido "Temporizador": cada toque pasa a 15, 30, 60 minutos y apagado (la música se detiene sola). */
@AndroidEntryPoint
class SleepTimerTileService : TileService() {

    @Inject lateinit var controller: PlaybackController

    override fun onStartListening() = show()

    override fun onClick() {
        val current = minutesLeft()
        val next = STEPS.firstOrNull { it > (current ?: 0) }
        controller.setSleepTimer(next?.let { SleepTimer.At(System.currentTimeMillis() + it * MS_PER_MINUTE) })
        show(next)
    }

    private fun minutesLeft(): Int? = (controller.state.value.sleepTimer as? SleepTimer.At)
        ?.let { ((it.endsAtMs - System.currentTimeMillis()) / MS_PER_MINUTE).toInt() + 1 }
        ?.takeIf { it > 0 }

    private fun show(minutes: Int? = minutesLeft()) {
        qsTile?.apply {
            label = getString(R.string.tile_timer)
            subtitleIfSupported(minutes?.let { getString(R.string.tile_timer_minutes, it) } ?: getString(R.string.tile_timer_off))
            state = if (minutes != null) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            updateTile()
        }
    }

    private companion object {
        val STEPS = listOf(15, 30, 60)
        const val MS_PER_MINUTE = 60_000L
    }
}

/** El subtítulo de los ajustes rápidos existe desde Android 10. */
private fun Tile.subtitleIfSupported(text: String?) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) subtitle = text
}
