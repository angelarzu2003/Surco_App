package dev.angel.sonora.feature.video

/** Lo que se puede hacer desde debajo del video. */
internal class DetailsActions(
    val qualityLabel: String?,
    val onQuality: (() -> Unit)?,
    val onRetry: () -> Unit,
    val onOpen: (String) -> Unit,
    /** "Solo audio": quitar o devolver la imagen. */
    val onAudioOnly: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onDownload: () -> Unit,
    val onFloatingWindow: () -> Unit,
    val onCast: () -> Unit,
    /** Se está transmitiendo este video: el botón lo dice. */
    val casting: Boolean = false,
)
