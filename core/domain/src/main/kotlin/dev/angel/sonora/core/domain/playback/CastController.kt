package dev.angel.sonora.core.domain.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Un aparato de la red que reproduce lo que le mandan (DLNA/UPnP): una Xbox, una Smart TV, una bocina de red. */
data class CastDevice(val id: String, val name: String, val model: String? = null)

/** Lo que pasa con la transmisión a otro aparato. */
data class CastStatus(
    val searching: Boolean = false,
    val devices: List<CastDevice> = emptyList(),
    val connecting: CastDevice? = null,
    val connected: CastDevice? = null,
    /** Último problema (no se encontró nada, el aparato no respondió); null si todo va bien. */
    val error: CastError? = null,
    /**
     * Mientras se transmite al navegador (o se espera a que lo abran): la dirección que se escribe en Edge de la Xbox o
     * en la tele, sin "http://" ("192.168.0.5:8765/1234").
     */
    val browserAddress: String? = null,
    /** Ya se transmitió alguna vez a esta misma dirección: la página seguramente quedó anclada en la Xbox. */
    val browserKnown: Boolean = false,
    /** La dirección cambió desde la última vez (el Wi-Fi le dio otra IP al teléfono): hay que volver a anclarla. */
    val browserMoved: Boolean = false,
)

/** Una Xbox encontrada en la red: tocarla abre la página de Surco en su Edge (Play To queda como segunda opción). */
val CastDevice.isXbox: Boolean get() = listOfNotNull(name, model).any { it.contains("xbox", ignoreCase = true) }

/** El navegador (Edge de la Xbox, una tele, una PC) como aparato: no se busca, se abre la página de Surco en él. */
val BROWSER_DEVICE = CastDevice(id = "browser", name = "browser")

/** NO_PERMISSION: Android 17+ sin el permiso de red local ([LOCAL_NETWORK_PERMISSION]); la búsqueda no sale del teléfono. */
enum class CastError { NO_WIFI, NOTHING_FOUND, NOT_PLAYING, DEVICE_FAILED, NO_PERMISSION }

/** Android 17 (API 37) bloquea la red local a las apps que lo apuntan si no tienen este permiso. */
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
const val LOCAL_NETWORK_SDK = 37

/**
 * Transmitir a otro aparato de la misma red Wi-Fi (DLNA "Play To"). El teléfono sigue llevando la cola y sirve el audio;
 * el otro aparato solo lo reproduce.
 */
interface CastController {
    val status: StateFlow<CastStatus>

    /** Busca aparatos en la red (unos segundos). */
    fun search()

    fun connect(device: CastDevice)

    /** Deja de transmitir; la música sigue en el teléfono donde iba. */
    fun disconnect()

    /**
     * Abre la página de Surco para un navegador de la misma red (sin Play To ni DLNA): cuando en la Xbox o la tele se
     * abre la dirección de [CastStatus.browserAddress] y se presiona "Escuchar aquí", la música pasa ahí.
     */
    fun castToBrowser() = Unit

    /** El video que se está transmitiendo (null si no hay); la música va aparte, en [status]. */
    val videoStatus: StateFlow<VideoCastStatus?> get() = NO_VIDEO

    /** Transmite un video de YouTube: el teléfono junta imagen y sonido y el aparato lo reproduce. */
    fun castVideo(device: CastDevice, video: CastVideo) = Unit

    fun toggleVideo() = Unit

    /** Adelanta o regresa: el teléfono le vuelve a mandar el video desde ahí (funciona en cualquier aparato). */
    fun seekVideo(positionMs: Long) = Unit

    fun stopVideo() = Unit
}

/** Sin video transmitiéndose (para quien no transmite videos). */
private val NO_VIDEO: StateFlow<VideoCastStatus?> = MutableStateFlow(null)

/**
 * Un video de YouTube para transmitir: imagen H.264 (hasta 1080p) y sonido AAC por separado, como los da YouTube.
 * [videoUrl] y [audioUrl] son las direcciones de la calidad elegida.
 */
data class CastVideo(
    val id: String,
    val title: String,
    val channel: String,
    val thumbnailUrl: String?,
    val durationMs: Long,
    val videoUrl: String,
    val audioUrl: String,
    val height: Int,
    val fps: Int,
    val startMs: Long = 0,
)

data class VideoCastStatus(
    val device: CastDevice,
    val video: CastVideo,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    /** El aparato no pudo con el video (o se perdió la conexión). */
    val failed: Boolean = false,
)

/**
 * Junta imagen y sonido en un solo video MPEG-TS desde [startMs] (lo implementa el módulo de videos, que sabe pedirle
 * los trozos a YouTube). Se escribe en [out] hasta terminar o hasta que el aparato cierre la conexión.
 */
interface VideoCastSource {
    fun stream(video: CastVideo, startMs: Long, out: java.io.OutputStream)
}
