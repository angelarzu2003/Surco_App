package dev.angel.sonora.engine.playback

import android.os.Bundle
import androidx.media3.session.SessionCommand
import dev.angel.sonora.core.domain.model.SleepTimer

/**
 * El temporizador viaja del controlador al servicio como comando propio de la sesión y vuelve como "extras" de
 * la sesión, así la UI lo muestra aunque se haya cerrado y vuelto a abrir.
 */
internal object SleepTimerCommands {
    const val ACTION = "dev.angel.sonora.SLEEP_TIMER"
    val COMMAND = SessionCommand(ACTION, Bundle.EMPTY)

    private const val KEY_ENDS_AT = "sleepEndsAt"
    private const val KEY_END_OF_TRACK = "sleepEndOfTrack"

    fun toBundle(timer: SleepTimer?): Bundle = Bundle().apply {
        when (timer) {
            is SleepTimer.At -> putLong(KEY_ENDS_AT, timer.endsAtMs)
            SleepTimer.EndOfTrack -> putBoolean(KEY_END_OF_TRACK, true)
            null -> Unit
        }
    }

    fun fromBundle(bundle: Bundle?): SleepTimer? = when {
        bundle == null -> null
        bundle.getBoolean(KEY_END_OF_TRACK, false) -> SleepTimer.EndOfTrack
        bundle.containsKey(KEY_ENDS_AT) -> SleepTimer.At(bundle.getLong(KEY_ENDS_AT))
        else -> null
    }
}
