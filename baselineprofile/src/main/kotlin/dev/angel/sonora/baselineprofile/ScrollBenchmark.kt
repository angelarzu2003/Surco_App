package dev.angel.sonora.baselineprofile

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.Direction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fluidez al desplazarse (tiempo de cada cuadro): Inicio y la lista de Canciones, con todos los efectos y con Modo Eco.
 * `frameDurationCpuMs` es lo que tarda la app en preparar un cuadro; `frameOverrunMs`, cuánto se pasó del tiempo de la
 * pantalla (negativo = sobró tiempo; positivo = el cuadro llegó tarde y se nota el tirón).
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun homeAllEffects() = scroll(ALL_EFFECTS, songs = false)

    @Test
    fun homeEco() = scroll(ECO, songs = false)

    @Test
    fun songsAllEffects() = scroll(ALL_EFFECTS, songs = true)

    @Test
    fun songsEco() = scroll(ECO, songs = true)

    private fun scroll(performance: String, songs: Boolean) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(BaselineProfileMode.Require),
        iterations = ITERATIONS,
        startupMode = StartupMode.WARM,
        setupBlock = {
            grantPermissions()
            startActivityAndWait()
            dismissFirstRun()
            setPerformance(performance)
            if (songs) openSongs() else waitForHome()
        },
    ) {
        repeat(FLINGS) { flingList(Direction.DOWN) }
        flingList(Direction.UP)
    }

    private companion object {
        const val ITERATIONS = 5
        const val FLINGS = 3
        const val ALL_EFFECTS = "All effects|Todos los efectos"
        const val ECO = "Eco mode|Modo Eco"
    }
}
