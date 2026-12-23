package dev.angel.sonora.health

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.repository.AppNotes
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SelfCheck
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Toma nota de cómo va la app mientras se usa: recibe los fallos que se resuelven solos ([Faults]), mide los cuadros y
 * al salir de la app deja una línea con el resumen de la sesión. Con la app ya fuera, la app se revisa a sí misma una
 * vez al día ([SelfCheck]).
 */
@Singleton
class SessionNotes @Inject constructor(
    private val notes: AppNotes,
    private val problems: ProblemLog,
    private val diagnostics: Diagnostics,
    private val selfCheck: Provider<SelfCheck>,
    private val playback: Provider<PlaybackController>,
    private val network: Provider<NetworkStatus>,
) : Application.ActivityLifecycleCallbacks {

    private val tally = SessionTally()
    private val frames = FrameWatch(tally)
    private val scope = backgroundScope(Dispatchers.Default)
    private var visible = 0
    private var shownAt = 0L
    private var observing = false

    fun start(app: Application) {
        Faults.sink = Faults.Sink { what, error, detail ->
            tally.fault(what)
            problems.record(what, error, detail)
        }
        app.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        if (visible++ == 0) shownAt = SystemClock.elapsedRealtime()
        observe()
    }

    override fun onActivityStopped(activity: Activity) {
        // Al rotar, la pantalla se crea otra vez: no se salió de la app.
        if (--visible > 0 || activity.isChangingConfigurations) return
        val now = SystemClock.elapsedRealtime()
        val line = tally.close(now - shownAt, javaMb(), Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB, now)
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())
        diagnostics.event("sesión", line)
        notes.session("$date · ${BuildConfig.VERSION_NAME} · $line")
        scope.launch {
            delay(SETTLE_MS)
            if (visible == 0) selfCheck.get().runIfDue()
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = frames.attach(activity)

    override fun onActivityDestroyed(activity: Activity) = frames.detach(activity)

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    /** Desde la primera pantalla: Android también crea el proceso para el widget o la revisión de versiones. */
    private fun observe() {
        if (observing) return
        observing = true
        val state = playback.get().state
        scope.launch { state.map { it.current?.trackId }.distinctUntilChanged().filter { it != null }.collect { tally.song() } }
        scope.launch {
            state.map { it.isPlaying }.distinctUntilChanged().collect { tally.playing(it, SystemClock.elapsedRealtime()) }
        }
        scope.launch { network.get().canStream.drop(1).filter { !it }.collect { tally.lostNetwork() } }
    }

    private fun javaMb(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() } / BYTES_PER_MB

    private companion object {
        const val BYTES_PER_MB = 1_048_576L

        /** Que primero termine de guardar la copia de los datos. */
        const val SETTLE_MS = 5_000L
    }
}
