package dev.angel.sonora.feature.search

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import kotlin.math.abs

/** Una canción encontrada: la de internet o, si ya la tienes, la tuya (suena sin gastar datos y con la calidad de tu archivo). */
internal sealed interface SongResult {
    data class Online(val track: RemoteTrack) : SongResult

    data class Mine(val track: Track) : SongResult
}

/**
 * Lo encontrado en internet, en su orden, con las que ya tienes ([mine]) en lugar de las de internet: mismo nombre, mismo artista
 * y casi la misma duración, porque una versión en vivo es otra canción.
 */
internal fun preferMine(found: List<RemoteTrack>, mine: List<Track>): List<SongResult> {
    val owned = mine.groupBy { sameSongKey(it.title, it.artist) }
    return found.map { online ->
        owned[sameSongKey(online.title, online.artist)]
            ?.firstOrNull { online.durationMs <= 0 || abs(it.durationMs - online.durationMs) <= SAME_LENGTH_MS }
            ?.let(SongResult::Mine)
            ?: SongResult.Online(online)
    }
}

/** Misma canción aunque cambien mayúsculas o espacios: "The Less I Know The Better" / "the less i know the better". */
internal fun sameSongKey(title: String, artist: String): String =
    "${title.trim().lowercase().replace(SPACES, " ")}|${artist.trim().lowercase().replace(SPACES, " ")}"

private val SPACES = Regex("\\s+")
private const val SAME_LENGTH_MS = 10_000L
