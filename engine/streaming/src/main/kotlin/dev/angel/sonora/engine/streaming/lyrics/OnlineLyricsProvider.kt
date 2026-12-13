package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.Track

/** Letra encontrada en una fuente en línea: LRC, texto sin tiempos o instrumental. */
data class FoundLyrics(val syncedLrc: String?, val plain: String?, val instrumental: Boolean = false)

/** Una fuente de letras en línea. Agregar otra es implementar esto y registrarla con Hilt (`@IntoSet`). */
interface OnlineLyricsProvider {
    val source: LyricsSource

    /** null = no la tiene. Lanza IOException si no respondió. */
    suspend fun find(track: Track): FoundLyrics?
}
