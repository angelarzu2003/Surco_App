package dev.angel.sonora.feature.player

import androidx.compose.ui.graphics.Color

/** Lo que va en la tarjeta además de los versos. */
internal data class LyricsCardSong(val title: String, val artist: String, val artworkUri: String?, val tint: Color)
