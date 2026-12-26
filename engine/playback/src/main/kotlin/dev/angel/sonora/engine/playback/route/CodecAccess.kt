package dev.angel.sonora.engine.playback.route

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.os.Build
import androidx.annotation.RequiresApi
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.CodecSetup
import java.lang.reflect.InvocationTargetException

/**
 * Leer y pedir el códec de unos audífonos. Android no publica estos dos métodos para las apps, pero deja usarlos a la que
 * esté vinculada con esos audífonos (ver [CompanionLink]); a las demás les responde que no.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object CodecAccess {
    /** null si Android no lo dice (sin vincular es lo normal: no se anota como fallo). */
    @SuppressLint("DiscouragedPrivateApi")
    fun status(profile: BluetoothA2dp, device: BluetoothDevice, expected: Boolean): BluetoothCodecStatus? = call(note = expected) {
        BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java).invoke(profile, device) as? BluetoothCodecStatus
    }

    /** Vale hasta que los audífonos se desconecten. Android no contesta: el cambio llega como aviso si lo hizo. */
    @SuppressLint("DiscouragedPrivateApi")
    fun ask(profile: BluetoothA2dp, device: BluetoothDevice, setup: CodecSetup) {
        val config = BluetoothCodecConfig.Builder()
            .setCodecType(setup.type)
            .setCodecPriority(BluetoothCodecConfig.CODEC_PRIORITY_HIGHEST)
            .setSampleRate(setup.sampleRates)
            .setBitsPerSample(setup.bits)
            .setChannelMode(setup.channels)
            .setCodecSpecific1(setup.detail)
            .build()
        call(note = true) {
            BluetoothA2dp::class.java
                .getMethod("setCodecConfigPreference", BluetoothDevice::class.java, BluetoothCodecConfig::class.java)
                .invoke(profile, device, config)
        }
    }

    fun setup(config: BluetoothCodecConfig) = CodecSetup(
        type = config.codecType,
        sampleRates = config.sampleRate,
        bits = config.bitsPerSample,
        channels = config.channelMode,
        detail = config.codecSpecific1,
    )

    private fun <T> call(note: Boolean, block: () -> T): T? = try {
        block()
    } catch (e: InvocationTargetException) {
        if (note) Faults.note(ErrorCode.PLAY_BLUETOOTH_CODEC, e.targetException)
        null
    } catch (e: ReflectiveOperationException) {
        if (note) Faults.note(ErrorCode.PLAY_BLUETOOTH_CODEC, e)
        null
    }
}
