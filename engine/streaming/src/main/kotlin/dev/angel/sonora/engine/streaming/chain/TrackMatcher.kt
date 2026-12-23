package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.RemoteTrack
import java.text.Normalizer
import kotlin.math.abs

/**
 * Decide si dos resultados son la misma canción (Plan D y "Buscar mejor versión"): título y artista
 * equivalentes sin acentos, mayúsculas ni adornos ("(Official Video)", "feat. …"), y duración parecida.
 */
object TrackMatcher {
    private val DECORATIONS = Regex(
        "\\s*[(\\[][^)\\]]*(official|oficial|video|audio|lyric|letra|remaster|hd|4k|visualizer)[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE,
    )
    private val FEATURING = Regex("\\s+(feat\\.?|ft\\.?|featuring|con)\\s+.*$", RegexOption.IGNORE_CASE)
    private val CHANNEL = Regex("\\s+-\\s+Topic$|VEVO$", RegexOption.IGNORE_CASE)
    private val APOSTROPHES = Regex("(?<=\\p{L})['’´`](?=\\p{L})")
    private val NON_ALPHANUMERIC = Regex("[^\\p{L}\\p{N}]+")
    private val DIACRITICS = Regex("\\p{Mn}+")
    private val TITLE_DASH = Regex("\\s[-–—]\\s")

    fun sameSong(reference: RemoteTrack, title: String, artist: String, durationMs: Long, toleranceMs: Long): Boolean {
        val durationOk = reference.durationMs <= 0 || durationMs <= 0 || abs(reference.durationMs - durationMs) <= toleranceMs
        if (!durationOk || !sameArtist(reference.artist, artist)) return false
        // Los videos suelen llamarse "Artista - Título" (Invidious, canales de artista): se compara sin el artista delante.
        return sameText(reference.title, title) ||
            sameText(withoutArtist(reference.title, reference.artist), withoutArtist(title, artist.ifBlank { reference.artist }))
    }

    /** "Bad Bunny - Tití Me Preguntó" → "Tití Me Preguntó", solo si lo de antes del guion es ese artista. */
    private fun withoutArtist(title: String, artist: String): String {
        val parts = title.split(TITLE_DASH, limit = 2)
        if (parts.size < 2) return title
        val left = normalize(parts[0])
        val who = channelArtist(artist)
        val named = left.isNotEmpty() && who.isNotEmpty() && (" $who ".contains(" $left ") || " $left ".contains(" $who "))
        return if (named) parts[1] else title
    }

    /**
     * Más estricto que [sameSong], para cambiar de archivo sin preguntar: el título igual (no solo el comienzo: "X (Live)" o
     * "X (Remix)" son otra grabación), el artista conocido en los dos y las dos duraciones conocidas y parecidas.
     */
    fun sameRecording(reference: RemoteTrack, other: RemoteTrack, toleranceMs: Long): Boolean {
        val known = reference.durationMs > 0 && other.durationMs > 0
        val sameLength = known && abs(reference.durationMs - other.durationMs) <= toleranceMs
        val artist = channelArtist(reference.artist)
        val otherArtist = normalize(other.artist)
        val sameArtist = artist.isNotEmpty() && otherArtist.isNotEmpty() &&
            (" $artist ".contains(" $otherArtist ") || " $otherArtist ".contains(" $artist "))
        // Los videos suelen llamarse "Artista - Título".
        val title = normalize(reference.title)
        val otherTitle = normalize(other.title)
        val sameTitle = otherTitle.isNotEmpty() && (otherTitle == title || otherTitle == title.removePrefix("$artist "))
        return !other.live && sameLength && sameArtist && sameTitle
    }

    /** El título igual, no solo el comienzo ("X (Remix)" es otra grabación), con o sin el artista delante. */
    fun sameTitle(reference: RemoteTrack, other: RemoteTrack): Boolean {
        val title = normalize(withoutArtist(reference.title, reference.artist))
        return title == normalize(withoutArtist(other.title, other.artist.ifBlank { reference.artist }))
    }

    /** "Shakira - Hips Don't Lie" subida por otro canal: la canción con el artista de su título. null si ya es el suyo. */
    fun namedInTitle(track: RemoteTrack): RemoteTrack? {
        val (artist, title) = track.title.split(TITLE_DASH, limit = 2).map { it.trim() }.takeIf { it.size == 2 } ?: return null
        val known = normalize(artist).isNotEmpty() && normalize(title).isNotEmpty()
        return track.copy(title = title, artist = artist).takeIf { known && !sameArtist(channelArtist(track.artist), artist) }
    }

    /** La misma canción tocada en un concierto: mismo título y artista, y cualquier duración. */
    fun sameSongLive(reference: RemoteTrack, other: RemoteTrack): Boolean {
        val studio = reference.copy(durationMs = 1)
        return other.live && sameRecording(studio, other.copy(live = false, durationMs = 1), 0)
    }

    /** El artista sin el adorno de su canal ("Faros - Topic", "FarosVEVO"). */
    fun channelArtist(artist: String): String = normalize(artist.replace(CHANNEL, ""))

    fun normalize(text: String): String {
        val plain = Normalizer.normalize(text.replace(DECORATIONS, "").replace(FEATURING, ""), Normalizer.Form.NFD)
            .replace(DIACRITICS, "")
            // "Don't" y "Dont" son la misma palabra.
            .replace(APOSTROPHES, "")
            .lowercase()
        return plain.replace(NON_ALPHANUMERIC, " ").trim()
    }

    private fun sameText(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.startsWith(y) || y.startsWith(x))
    }

    /**
     * El artista puede venir vacío o con más nombres ("Daft Punk, Pharrell"); basta con que uno contenga al otro, también
     * en otro orden ("Bad Bunny, Jhay Cortez" y "Jhay Cortez & Bad Bunny").
     */
    private fun sameArtist(a: String, b: String): Boolean {
        val x = normalize(a)
        val y = normalize(b)
        // Con uno vacío, el otro siempre lo "contiene".
        if (x.contains(y) || y.contains(x)) return true
        val xs = x.split(' ').toSet()
        val ys = y.split(' ').toSet()
        return xs.containsAll(ys) || ys.containsAll(xs)
    }
}
