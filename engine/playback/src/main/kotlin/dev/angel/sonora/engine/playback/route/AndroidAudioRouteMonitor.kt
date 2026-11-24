package dev.angel.sonora.engine.playback.route

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecConfig
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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
import dev.angel.sonora.core.domain.model.BluetoothCodecFlags
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.repository.ProblemLog
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lee por dónde sale el audio. El codec Bluetooth lo negocia Android con los audífonos: una app no puede forzarlo, y
 * preguntar cuál usa es solo para el sistema. Lo que sí llega (Android 13+, permiso "Dispositivos cercanos") es el
 * aviso que Android manda al conectar los audífonos o cambiar de códec: el que usa y los que pueden usar con este
 * teléfono. Se guarda ([HeadphonesStore]) para mostrarlo en "Tus audífonos" aunque el aviso haya llegado antes.
 * Además (Android 15+) se sabe qué codecs soporta el teléfono.
 */
@Singleton
class AndroidAudioRouteMonitor @Inject constructor(@ApplicationContext private val context: Context, private val problems: ProblemLog) :
    AudioRouteMonitor {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val store = HeadphonesStore(context)
    private val _route = MutableStateFlow(AudioRoute())
    override val route: StateFlow<AudioRoute> = _route.asStateFlow()
    private val _knownHeadphones = MutableStateFlow<List<Headphones>>(emptyList())
    override val knownHeadphones: StateFlow<List<Headphones>> = _knownHeadphones.asStateFlow()

    @Volatile private var a2dp: BluetoothA2dp? = null

    @Volatile private var connectingA2dp = false

    @Volatile private var listening = false

    /** Audífonos a los que ya se les preguntó el códec en esta sesión (para no preguntar en cada actualización). */
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()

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
        val bluetooth = output == AudioOutput.BLUETOOTH
        val permitted = hasBluetoothPermission()
        val needsPermission = bluetooth && Build.VERSION.SDK_INT >= HEADPHONES_API && !permitted
        if (permitted) listenToCodecChanges()
        val codecs = if (bluetooth && permitted && Build.VERSION.SDK_INT >= CODEC_API) readSupportedCodecs() else emptyList()
        val name = device?.productName?.toString()?.takeIf { it.isNotBlank() }
        val headphones = if (bluetooth) connectedHeadphones(device, name, permitted) else null
        _route.value = AudioRoute(output, name, codecs, needsPermission, bitPerfect, headphones)
        _knownHeadphones.value = (listOfNotNull(headphones) + store.all().filterNot { it.id == headphones?.id })
    }

    /** Los audífonos conectados con lo último que se sabe de ellos; si no se sabe nada, se intenta preguntar. */
    private fun connectedHeadphones(device: AudioDeviceInfo?, name: String?, permitted: Boolean): Headphones {
        // La dirección de un AudioDeviceInfo existe desde Android 9.
        val address = if (device != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            device.address.takeIf { it.isNotBlank() && it != NO_ADDRESS }
        } else {
            null
        }
        val id = address?.let(HeadphonesStore::idFor) ?: UNKNOWN_ID
        val saved = store.get(id)
        // Una vez por audífonos y sesión: preguntar en cada actualización no cambia la respuesta.
        val canAsk = permitted && Build.VERSION.SDK_INT >= HEADPHONES_API
        if (canAsk && address != null && asked.add(id)) askCodecStatus(address)
        return (saved ?: Headphones(id, name, inUse = null, capabilities = emptyList(), seenAtMs = System.currentTimeMillis()))
            .copy(name = name ?: saved?.name, connected = true)
    }

    /** Escucha el aviso de Android "cambió el códec" (también llega al conectar los audífonos). */
    private fun listenToCodecChanges() {
        if (listening || Build.VERSION.SDK_INT < HEADPHONES_API) return
        listening = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (Build.VERSION.SDK_INT >= HEADPHONES_API) onCodecChanged(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_CODEC_CONFIG_CHANGED), ContextCompat.RECEIVER_EXPORTED)
    }

    @RequiresApi(HEADPHONES_API)
    private fun onCodecChanged(intent: Intent) {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        val status = intent.getParcelableExtra(BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java) ?: return
        remember(device, status)
    }

    @SuppressLint("MissingPermission") // Solo se llega con el permiso concedido.
    @RequiresApi(HEADPHONES_API)
    private fun remember(device: BluetoothDevice, status: BluetoothCodecStatus) {
        val id = HeadphonesStore.idFor(device.address)
        fun codec(config: BluetoothCodecConfig) = BluetoothCodecFlags.codec(config.codecType, config.sampleRate, config.bitsPerSample)
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: store.get(id)?.name
        val capabilities = BluetoothCodecFlags.capabilities(status.codecsSelectableCapabilities.mapNotNull(::codec))
        val inUse = status.codecConfig?.let(::codec)
        val before = store.get(id)?.inUse
        // Una bajada de códec con la música sonando ("la calidad baja de golpe") queda en el registro de fallos, con su hora.
        if (before != null && inUse != null && inUse.kind.rank < before.kind.rank) {
            problems.record(PROBLEM_WHERE, CodecDrop("${before.kind.displayName} → ${inUse.kind.displayName}"))
        }
        store.save(Headphones(id, name, inUse, capabilities, System.currentTimeMillis()))
        mainHandler.post { refresh() }
    }

    /**
     * Preguntar el códec es solo para el sistema; algunos teléfonos igual lo responden. Si no, queda lo guardado o el
     * próximo aviso de Android (al volver a conectar los audífonos).
     */
    @SuppressLint("MissingPermission", "DiscouragedPrivateApi")
    @RequiresApi(HEADPHONES_API)
    private fun askCodecStatus(address: String) {
        val profile = a2dp ?: run {
            asked.remove(HeadphonesStore.idFor(address))
            connectA2dp()
            return
        }
        val device = runCatching { profile.connectedDevices }.getOrNull()?.firstOrNull { it.address.equals(address, ignoreCase = true) }
            ?: return
        val status = runCatching {
            BluetoothA2dp::class.java.getMethod(
                "getCodecStatus",
                BluetoothDevice::class.java,
            ).invoke(profile, device) as? BluetoothCodecStatus
        }.getOrNull() ?: return
        remember(device, status)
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
        if (!hasBluetoothPermission() || connectingA2dp) return
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        connectingA2dp = true
        adapter.getProfileProxy(
            context,
            object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    a2dp = proxy as? BluetoothA2dp
                    connectingA2dp = false
                    refresh()
                }

                override fun onServiceDisconnected(profile: Int) {
                    a2dp = null
                    connectingA2dp = false
                }
            },
            BluetoothProfile.A2DP,
        )
    }

    private companion object {
        /** BluetoothA2dp.getSupportedCodecTypes() es pública desde Android 15. */
        const val CODEC_API = Build.VERSION_CODES.VANILLA_ICE_CREAM

        /** BluetoothCodecStatus y su extra son públicos desde Android 13. */
        const val HEADPHONES_API = Build.VERSION_CODES.TIRAMISU

        /** El aviso de Android al cambiar el códec (su constante no es pública; el texto es el mismo desde Android 8). */
        const val ACTION_CODEC_CONFIG_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"
        const val NO_ADDRESS = "00:00:00:00:00:00"
        const val UNKNOWN_ID = "sin-direccion"
        const val PROBLEM_WHERE = "audifonos"

        val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}

/** Los audífonos pasaron a un códec peor (p. ej. "LDAC → SBC"): se anota en el registro de fallos, no se muestra. */
class CodecDrop(change: String) : Exception("Los audífonos bajaron de códec: $change")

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
