package dev.angel.sonora.engine.playback.route

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lee por dónde sale el audio. El codec Bluetooth lo negocia Android con los audífonos: una app no puede leer
 * el activo ni forzarlo. Lo que sí expone (Android 15+, permiso de Bluetooth) es qué codecs soporta el teléfono.
 */
@Singleton
class AndroidAudioRouteMonitor @Inject constructor(@ApplicationContext private val context: Context) : AudioRouteMonitor {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _route = MutableStateFlow(AudioRoute())
    override val route: StateFlow<AudioRoute> = _route.asStateFlow()

    @Volatile private var a2dp: BluetoothA2dp? = null

    /** Marca que la salida bit-perfect está activa (la pone el servicio de reproducción). */
    @Volatile var bitPerfect: Boolean = false
        set(value) {
            field = value
            refresh()
        }

    init {
        audioManager.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
            },
            mainHandler,
        )
        refresh()
    }

    override fun refresh() {
        val device = activeOutput()
        val output = AudioOutputs.classify(device?.type)
        val bluetooth = output == AudioOutput.BLUETOOTH && Build.VERSION.SDK_INT >= CODEC_API
        val needsPermission = bluetooth && !hasBluetoothPermission()
        val codecs = if (bluetooth && !needsPermission) readSupportedCodecs() else emptyList()
        _route.value = AudioRoute(output, device?.productName?.toString()?.takeIf { it.isNotBlank() }, codecs, needsPermission, bitPerfect)
    }

    /** La salida real de la música: Android 13+ lo dice directo; antes se infiere por prioridad. */
    private fun activeOutput(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            audioManager.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES).firstOrNull()?.let { return it }
        }
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).minByOrNull { AudioOutputs.priority(it.type) }
    }

    /** El permiso existe desde Android 12; antes de eso los codecs tampoco se pueden leer. */
    private fun hasBluetoothPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // Se revisa antes con hasBluetoothPermission().
    @RequiresApi(CODEC_API)
    private fun readSupportedCodecs(): List<String> {
        val profile = a2dp ?: run {
            connectA2dp()
            return emptyList()
        }
        return try {
            profile.supportedCodecTypes.map { it.codecName }.filter { it.isNotBlank() }.distinct()
        } catch (
            // Algunos fabricantes protegen o no implementan esta API.
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectA2dp() {
        if (!hasBluetoothPermission()) return
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        adapter.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    a2dp = proxy as? BluetoothA2dp
                    refresh()
                }

                override fun onServiceDisconnected(profile: Int) {
                    a2dp = null
                }
            },
            BluetoothProfile.A2DP,
        )
    }

    private companion object {
        /** BluetoothA2dp.getSupportedCodecTypes() es pública desde Android 15. */
        const val CODEC_API = Build.VERSION_CODES.VANILLA_ICE_CREAM

        val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}

/** Clasificación de dispositivos de salida, compartida con el registro de escuchas. */
@SuppressLint("InlinedApi")
internal object AudioOutputs {
    private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
    private val USB = setOf(AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY)
    private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG)

    fun classify(type: Int?): AudioOutput = when (type) {
        null -> AudioOutput.UNKNOWN
        in BLUETOOTH -> AudioOutput.BLUETOOTH
        in USB -> AudioOutput.USB
        in WIRED -> AudioOutput.WIRED
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioOutput.SPEAKER
        else -> AudioOutput.UNKNOWN
    }

    /** Menor = más probable que sea la salida activa (Android prefiere lo último conectado). */
    fun priority(type: Int): Int = PRIORITY.indexOf(classify(type))

    private val PRIORITY = listOf(AudioOutput.BLUETOOTH, AudioOutput.USB, AudioOutput.WIRED, AudioOutput.SPEAKER, AudioOutput.UNKNOWN)

    /** Clasificación de la mejor salida entre las conectadas (para el registro de escuchas). */
    fun classifyBest(types: List<Int>): AudioOutput = classify(types.minByOrNull(::priority))
}
