package dev.angel.sonora.engine.playback.route

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothCodecStatus
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.BluetoothCodecFlags
import dev.angel.sonora.core.domain.model.BluetoothCodecKind
import dev.angel.sonora.core.domain.model.BluetoothQuality
import dev.angel.sonora.core.domain.model.CodecRequests
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.model.HeadphonesLink
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Lee por dónde sale el audio y, si es por Bluetooth, con qué códec. Hay dos formas de saberlo:
 * - El aviso que Android manda al conectar los audífonos o al cambiar de códec (Android 13+, permiso "Dispositivos
 *   cercanos"). Se guarda ([HeadphonesStore]) para mostrarlo aunque el aviso haya llegado antes.
 * - Con los audífonos vinculados ([CompanionLink]), preguntarlo cuando se quiera y pedirles el mejor ([CodecRequests]).
 *
 * Todo pasa en el hilo principal: los avisos de Android, los ajustes y lo que piden las pantallas.
 */
@Singleton
class AndroidAudioRouteMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    settings: SettingsRepository,
    private val problems: ProblemLog,
    private val diagnostics: Diagnostics,
) : AudioRouteMonitor {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val store = HeadphonesStore(context)
    private val link = CompanionLink(context)
    private val asks = CodecAsks()
    private val _route = MutableStateFlow(AudioRoute())
    override val route: StateFlow<AudioRoute> = _route.asStateFlow()
    private val _knownHeadphones = MutableStateFlow<List<Headphones>>(emptyList())
    override val knownHeadphones: StateFlow<List<Headphones>> = _knownHeadphones.asStateFlow()

    private var a2dp: BluetoothA2dp? = null
    private var connectingA2dp = false
    private var listening = false

    /** Qué pedirles a los audífonos vinculados; null hasta que se leen los ajustes. */
    private var quality: BluetoothQuality? = null

    /** Los que no están vinculados y ya se intentó preguntar en esta sesión: algunos teléfonos responden igual. */
    private val tried = mutableSetOf<String>()

    /** Marca que la salida bit-perfect está activa (la pone el servicio de reproducción). */
    var bitPerfect: Boolean = false
        set(value) {
            field = value
            publish()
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
        settings.settings.map { it.audio.bluetoothQuality }
            .distinctUntilChanged()
            .keepTrying(ErrorCode.PLAY_BLUETOOTH_CODEC)
            .onEach {
                quality = it
                askBestCodec()
            }
            .launchIn(backgroundScope(Dispatchers.Main))
    }

    override fun refresh() {
        if (Build.VERSION.SDK_INT >= HEADPHONES_API && hasBluetoothPermission()) {
            listenToCodecChanges()
            connectA2dp()
            readCodec()
        }
        publish()
    }

    /** Arma la ruta con lo que ya se sabe, sin volver a preguntar el códec. */
    private fun publish() {
        val device = activeOutput()
        val output = AudioOutputs.classify(device?.type)
        val name = device?.productName?.toString()?.takeIf { it.isNotBlank() }
        val base = AudioRoute(output, name, bitPerfect = bitPerfect, mixerRateHz = mixerRate())
        val route = if (output == AudioOutput.BLUETOOTH) bluetoothRoute(base, device) else base
        _route.value = route
        _knownHeadphones.value = listOfNotNull(route.headphones) + store.all().filterNot { it.id == route.headphones?.id }
    }

    private fun bluetoothRoute(base: AudioRoute, output: AudioDeviceInfo?): AudioRoute {
        val permitted = hasBluetoothPermission()
        val leAudio = AudioOutputs.isLeAudio(output?.type)
        val device = if (permitted && !leAudio) connectedDevice(output) else null
        return base.copy(
            supportedCodecs = if (permitted && Build.VERSION.SDK_INT >= CODEC_API) readSupportedCodecs() else emptyList(),
            codecsNeedPermission = Build.VERSION.SDK_INT >= HEADPHONES_API && !permitted,
            headphones = connectedHeadphones(device, base.deviceName, leAudio),
            leAudio = leAudio,
            link = when {
                device == null || !link.supported -> HeadphonesLink.NONE
                link.linked(device.address) -> HeadphonesLink.LINKED
                else -> HeadphonesLink.AVAILABLE
            },
        )
    }

    /** Los audífonos conectados con lo último que se sabe de ellos. */
    private fun connectedHeadphones(device: BluetoothDevice?, name: String?, leAudio: Boolean): Headphones {
        val id = device?.let { HeadphonesStore.idFor(it.address) } ?: UNKNOWN_ID
        val saved = store.get(id)
        // LE Audio solo tiene LC3; con los demás hay que esperar a que Android lo diga.
        val codec = if (leAudio) BluetoothCodec(BluetoothCodecKind.LC3) else saved?.inUse
        return Headphones(
            id = id,
            name = name ?: saved?.name,
            inUse = codec,
            capabilities = saved?.capabilities.orEmpty(),
            seenAtMs = saved?.seenAtMs ?: System.currentTimeMillis(),
            connected = true,
        )
    }

    /**
     * El aparato Bluetooth por el que suena. Android puede tapar media dirección en la salida de audio, así que se busca
     * entre los conectados: por la dirección (o lo que se ve de ella), por ser el único o por el nombre.
     */
    @SuppressLint("MissingPermission") // Solo se llega con el permiso concedido.
    private fun connectedDevice(output: AudioDeviceInfo?): BluetoothDevice? {
        val devices = nullOnFault(ErrorCode.PLAY_BLUETOOTH_CODEC) { a2dp?.connectedDevices }.orEmpty()
        val tail = if (output != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) output.address.takeLast(VISIBLE_ADDRESS) else ""
        return devices.firstOrNull { tail.isNotEmpty() && it.address.endsWith(tail, ignoreCase = true) }
            ?: devices.singleOrNull()
            ?: devices.firstOrNull { it.name == output?.productName?.toString() }
    }

    /** Escucha el aviso de Android "cambió el códec" (también llega al conectar los audífonos). */
    @RequiresApi(HEADPHONES_API)
    private fun listenToCodecChanges() {
        if (listening) return
        listening = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
                val status = intent.getParcelableExtra(BluetoothCodecStatus.EXTRA_CODEC_STATUS, BluetoothCodecStatus::class.java)
                if (status != null) onCodec(device, status)
                publish()
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_CODEC_CONFIG_CHANGED), ContextCompat.RECEIVER_EXPORTED)
    }

    /** Pregunta el códec de los audífonos por los que suena. Sin vincular, una vez por sesión: casi siempre responde que no. */
    @SuppressLint("MissingPermission")
    @RequiresApi(HEADPHONES_API)
    private fun readCodec() {
        val profile = a2dp ?: return
        val device = activeOutput()?.takeIf { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }?.let(::connectedDevice)
        asks.onlyConnected(setOfNotNull(device?.let { HeadphonesStore.idFor(it.address) }))
        if (device == null) return
        val linked = link.linked(device.address)
        if (!linked && !tried.add(HeadphonesStore.idFor(device.address))) return
        CodecAccess.status(profile, device, expected = linked)?.let { onCodec(device, it) }
    }

    /** Android dijo cómo van los audífonos [device]: se guarda y, si están vinculados y se puede mejorar, se pide. */
    @SuppressLint("MissingPermission")
    @RequiresApi(HEADPHONES_API)
    private fun onCodec(device: BluetoothDevice, status: BluetoothCodecStatus) {
        val id = HeadphonesStore.idFor(device.address)
        val options = status.codecsSelectableCapabilities.map(CodecAccess::setup)
        val inUse = status.codecConfig?.let(CodecAccess::setup)
        val before = store.get(id)
        val now = inUse?.toCodec()
        val name = runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: before?.name
        val capabilities = BluetoothCodecFlags.capabilities(options.mapNotNull { it.toCodec() })
        store.save(Headphones(id, name, now, capabilities, System.currentTimeMillis()))
        note(before?.inUse, now)

        val profile = a2dp ?: return
        val wanted = quality ?: return
        if (!link.linked(device.address)) return
        asks.next(id, CodecRequests.choose(inUse, options, wanted))?.let { best ->
            diagnostics.event(AREA, "Bluetooth: se pide ${best.toCodec()?.let(::describe)}")
            CodecAccess.ask(profile, device, best)
        }
    }

    /** Una bajada de códec con la música sonando ("la calidad baja de golpe") queda en el registro de fallos, con su hora. */
    private fun note(before: BluetoothCodec?, now: BluetoothCodec?) {
        if (now == null || now == before) return
        diagnostics.event(AREA, "Bluetooth: ${describe(now)}")
        if (before != null && now.kind.rank < before.kind.rank) {
            problems.record(ErrorCode.PLAY_BLUETOOTH_CODEC, detail = "${before.kind.displayName} → ${now.kind.displayName}")
        }
    }

    private fun describe(codec: BluetoothCodec): String = listOfNotNull(
        codec.kind.name,
        codec.sampleRateHz?.let { "$it Hz" },
        codec.bitsPerSample?.let { "$it bits" },
        codec.fixedKbps?.let { "$it kbps" },
    ).joinToString(" ")

    override fun askBestCodec() {
        asks.startOver()
        refresh()
    }

    override suspend fun linkHeadphones(): IntentSender? {
        val device = connectedDevice(activeOutput()) ?: return null
        return link.ask(device.address, onLinked = ::askBestCodec)
    }

    override fun unlinkHeadphones() {
        connectedDevice(activeOutput())?.let { link.forget(it.address) }
        publish()
    }

    /** La salida real de la música: Android 13+ lo dice directo; antes se infiere por prioridad. */
    private fun activeOutput(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            audioManager.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES).firstOrNull()?.let { return it }
        }
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).minByOrNull { AudioOutputs.priority(it.type) }
    }

    /** A cuántos Hz mezcla Android la música para la salida de ahora: si la canción va a otra, la convierte. */
    private fun mixerRate(): Int? = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC).takeIf { it > 0 }

    /** El permiso existe desde Android 12; antes de eso los codecs tampoco se pueden leer. */
    private fun hasBluetoothPermission(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // Se revisa antes con hasBluetoothPermission().
    @RequiresApi(CODEC_API)
    private fun readSupportedCodecs(): List<String> {
        val profile = a2dp ?: return emptyList()
        return try {
            profile.supportedCodecTypes.map { it.codecName }.filter { it.isNotBlank() }.distinct()
        } catch (
            // Algunos fabricantes protegen o no implementan esta API.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.PLAY_BLUETOOTH_CODEC, e)
            emptyList()
        }
    }

    private fun connectA2dp() {
        if (a2dp != null || connectingA2dp) return
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                a2dp = proxy as? BluetoothA2dp
                connectingA2dp = false
                refresh()
            }

            override fun onServiceDisconnected(profile: Int) {
                a2dp = null
                connectingA2dp = false
            }
        }
        connectingA2dp = true
        // Con el Bluetooth apagado algunos teléfonos responden que no: se vuelve a intentar en la próxima lectura.
        if (!adapter.getProfileProxy(context, listener, BluetoothProfile.A2DP)) connectingA2dp = false
    }

    private companion object {
        const val AREA = "audio"

        /** BluetoothA2dp.getSupportedCodecTypes() es pública desde Android 15. */
        const val CODEC_API = Build.VERSION_CODES.VANILLA_ICE_CREAM

        /** BluetoothCodecStatus y su extra son públicos desde Android 13. */
        const val HEADPHONES_API = Build.VERSION_CODES.TIRAMISU

        /** El aviso de Android al cambiar el códec (su constante no es pública; el texto es el mismo desde Android 8). */
        const val ACTION_CODEC_CONFIG_CHANGED = "android.bluetooth.a2dp.profile.action.CODEC_CONFIG_CHANGED"

        /** Lo que Android deja ver de una dirección tapada ("XX:XX:XX:XX:12:34"): sus dos últimos pares. */
        const val VISIBLE_ADDRESS = 5
        const val UNKNOWN_ID = "sin-direccion"

        val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}

/** Clasificación de dispositivos de salida, compartida con el registro de escuchas. */
@SuppressLint("InlinedApi")
internal object AudioOutputs {
    private val LE_AUDIO = setOf(AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
    private val BLUETOOTH = LE_AUDIO + AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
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

    fun isLeAudio(type: Int?): Boolean = type in LE_AUDIO

    /** Menor = más probable que sea la salida activa (Android prefiere lo último conectado). */
    fun priority(type: Int): Int = PRIORITY.indexOf(classify(type))

    private val PRIORITY = listOf(AudioOutput.BLUETOOTH, AudioOutput.USB, AudioOutput.WIRED, AudioOutput.SPEAKER, AudioOutput.UNKNOWN)

    /** Clasificación de la mejor salida entre las conectadas (para el registro de escuchas). */
    fun classifyBest(types: List<Int>): AudioOutput = classify(types.minByOrNull(::priority))
}
