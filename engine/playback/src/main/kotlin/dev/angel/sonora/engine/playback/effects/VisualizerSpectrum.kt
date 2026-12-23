package dev.angel.sonora.engine.playback.effects

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.playback.AudioSpectrum
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest

/** La sesión de audio del reproductor (la pone el servicio); el visualizador escucha esa sesión. */
@Singleton
class AudioSessionHolder @Inject constructor() {
    private val session = MutableStateFlow(0)
    val sessionId: StateFlow<Int> = session.asStateFlow()

    fun update(id: Int) {
        session.value = id
    }
}

/**
 * Espectro con [Visualizer] de Android sobre la sesión del reproductor: transformada de Fourier del audio que ya
 * suena (no del micrófono). Las bandas van espaciadas en escala logarítmica, como oye el oído.
 */
@Singleton
class VisualizerSpectrum @Inject constructor(@ApplicationContext private val context: Context, private val holder: AudioSessionHolder) :
    AudioSpectrum {

    override val permissionGranted: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun bands(count: Int): Flow<FloatArray> = holder.sessionId.flatMapLatest { session ->
        if (session == 0 || !permissionGranted) emptyFlow() else capture(session, count)
    }

    private fun capture(session: Int, count: Int): Flow<FloatArray> = callbackFlow {
        val visualizer = try {
            Visualizer(session).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(MAX_CAPTURE_SIZE)
                scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            // Sin permiso, efecto ocupado o salida bit-perfect: sin visualizador, la música sigue igual.
            Faults.note(ErrorCode.PLAY_VISUALIZER, e)
            close()
            return@callbackFlow
        }
        val listener = object : Visualizer.OnDataCaptureListener {
            override fun onWaveFormDataCapture(visualizer: Visualizer, waveform: ByteArray, samplingRate: Int) = Unit

            override fun onFftDataCapture(visualizer: Visualizer, fft: ByteArray, samplingRate: Int) {
                trySend(Spectrum.bands(fft, samplingRate / MILLIHERTZ, count))
            }
        }
        visualizer.setDataCaptureListener(listener, Visualizer.getMaxCaptureRate().coerceAtMost(CAPTURE_RATE_MILLIHERTZ), false, true)
        visualizer.enabled = true
        awaitClose {
            visualizer.enabled = false
            visualizer.release()
        }
    }

    private companion object {
        const val MAX_CAPTURE_SIZE = 1024
        const val MILLIHERTZ = 1000

        /** 20 cuadros por segundo: fluido sin gastar batería de más. */
        const val CAPTURE_RATE_MILLIHERTZ = 20_000
    }
}

/** De los bytes de la FFT de [Visualizer] a bandas 0–1 (separado para poder probarlo sin Android). */
internal object Spectrum {
    private const val MIN_HZ = 40.0
    private const val MAX_HZ = 16_000.0
    private const val FULL_SCALE_DB = 46f

    /** Por debajo de esto la barra queda abajo: así se ve el ritmo y no un muro de barras llenas. */
    private const val NOISE_FLOOR_DB = 14f
    private const val DB_PER_DECADE = 20f

    /** `fft`: [0] continua, [1] Nyquist, y después pares real/imaginario de cada frecuencia. */
    fun bands(fft: ByteArray, samplingRateHz: Int, count: Int): FloatArray {
        val bins = fft.size / 2
        val hzPerBin = samplingRateHz.toDouble() / fft.size
        val magnitudes = FloatArray(bins) { k ->
            if (k == 0) 0f else hypot(fft[2 * k].toFloat(), fft[2 * k + 1].toFloat())
        }
        return FloatArray(count) { band ->
            val from = (edge(band, count) / hzPerBin).toInt().coerceIn(1, bins - 1)
            val to = (edge(band + 1, count) / hzPerBin).toInt().coerceIn(from + 1, bins)
            val peak = (from until to).maxOf { magnitudes[it] }
            ((DB_PER_DECADE * log10(1 + peak) - NOISE_FLOOR_DB) / (FULL_SCALE_DB - NOISE_FLOOR_DB)).coerceIn(0f, 1f)
        }
    }

    private fun edge(index: Int, count: Int): Double = MIN_HZ * (MAX_HZ / MIN_HZ).pow(index.toDouble() / count)
}
