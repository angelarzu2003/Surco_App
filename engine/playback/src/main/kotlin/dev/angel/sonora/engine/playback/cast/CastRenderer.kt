package dev.angel.sonora.engine.playback.cast

/**
 * Lo que [CastPlayer] le pide al aparato que reproduce: un reproductor DLNA ([DlnaRenderer]) o la página de Surco abierta
 * en un navegador ([BrowserRenderer]). Si no responde, cada función lanza IOException.
 */
internal interface CastRenderer {
    /** Deja cambiar el volumen desde el teléfono. */
    val hasVolume: Boolean

    /** Le pone la canción ([url]) con sus datos para la pantalla ([metadata]: DIDL en DLNA, JSON en el navegador). */
    fun setUri(url: String, metadata: String)

    /** La dirección de la canción que tiene puesta. */
    fun currentUri(): String

    fun play()

    fun pause()

    fun stop()

    fun seek(positionMs: Long)

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING o NO_MEDIA_PRESENT (los nombres de DLNA). */
    fun transportState(): String

    fun position(): DlnaRenderer.Position

    /** Volumen 0-100; null si no se sabe. */
    fun volume(): Int?

    fun setVolume(value: Int)
}
