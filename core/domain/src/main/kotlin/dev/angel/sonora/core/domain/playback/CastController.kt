package dev.angel.sonora.core.domain.playback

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
)

enum class CastError { NO_WIFI, NOTHING_FOUND, NOT_PLAYING, DEVICE_FAILED }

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
}
