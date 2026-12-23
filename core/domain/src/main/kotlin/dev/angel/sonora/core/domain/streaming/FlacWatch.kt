package dev.angel.sonora.core.domain.streaming

import java.net.URLDecoder
import java.net.URLEncoder

/** Una canción que no estaba en FLAC y se vuelve a buscar cada tanto. */
data class WatchedSong(val title: String, val artist: String, val durationMs: Long) {

    /** Abre "Opciones de calidad" de la canción al tocar el aviso. */
    fun link(): String = PREFIX + listOf(title, artist, durationMs.toString()).joinToString("/") { URLEncoder.encode(it, UTF_8) }

    companion object {
        private const val PREFIX = "surco://calidad/"
        private const val UTF_8 = "UTF-8"
        private const val PARTS = 3

        /** null si [text] no es un enlace de [link]. */
        fun parse(text: String): WatchedSong? {
            if (!text.startsWith(PREFIX)) return null
            val parts = runCatching { text.removePrefix(PREFIX).split('/').map { URLDecoder.decode(it, UTF_8) } }.getOrNull()
            if (parts?.size != PARTS || parts[0].isBlank()) return null
            return WatchedSong(parts[0], parts[1], parts[2].toLongOrNull() ?: 0L)
        }
    }
}

/** "Avisarme si sale en FLAC": las canciones que se buscan otra vez en segundo plano; al aparecer, llega un aviso. */
interface FlacWatch {
    suspend fun isWatching(song: WatchedSong): Boolean

    suspend fun setWatching(song: WatchedSong, watching: Boolean)
}
