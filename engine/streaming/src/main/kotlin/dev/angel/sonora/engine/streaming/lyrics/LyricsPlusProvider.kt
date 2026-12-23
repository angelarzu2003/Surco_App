package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.engine.streaming.chain.TrackMatcher
import dev.angel.sonora.engine.streaming.net.ApiJson
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.net.get
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Letras de [LyricsPlus](https://github.com/ibratabian17/lyricsplus), un servicio de la comunidad que junta varias
 * fuentes y casi siempre trae el tiempo de cada palabra. Solo recibe título, artista y duración.
 */
class LyricsPlusProvider @Inject constructor(private val client: OkHttpClient) : OnlineLyricsProvider {

    override val source = LyricsSource.LYRICS_PLUS

    override suspend fun find(track: Track): FoundLyrics? {
        if (track.title.isBlank() || track.artist.isBlank()) return null
        var failure = IOException("LyricsPlus: sin respuesta")
        for (server in SERVERS) {
            try {
                val answer = withTimeoutOrNull(TIMEOUT_MS) { Answer(ask(server, track)) }
                if (answer != null) return answer.lyrics
            } catch (e: IOException) {
                failure = e
            }
        }
        throw failure
    }

    /** Distingue "no la tiene" (null adentro) de "no respondió a tiempo". */
    private class Answer(val lyrics: FoundLyrics?)

    private suspend fun ask(server: String, track: Track): FoundLyrics? {
        val url = "$server/v2/lyrics/get".toHttpUrl().newBuilder()
            .addQueryParameter("title", track.title)
            .addQueryParameter("artist", track.artist)
            .apply { if (track.durationMs > 0) addQueryParameter("duration", "${track.durationMs / MS_PER_SECOND}") }
            .build()
        val body = try {
            client.get(url)
        } catch (e: HttpStatusException) {
            if (e.code == NOT_FOUND) return null
            throw e
        }
        return parse(body, track)
    }

    internal companion object {
        val SERVERS = listOf("https://lyricsplus.binimum.org", "https://lyricsplus.prjktla.my.id")
        const val MS_PER_SECOND = 1000L
        const val TIMEOUT_MS = 8_000L
        const val NOT_FOUND = 404

        /** Si la última línea empieza después de que acaba la canción, es otra versión. */
        const val END_TOLERANCE_MS = 3_000L
        private const val MS_PER_MINUTE = 60_000L
        private const val MS_PER_HUNDREDTH = 10L
        private const val HUNDREDTHS = 100L
        private const val SECONDS = 60L

        /** La respuesta como LRC (con marcas por palabra si las trae); null si es de otra canción. */
        fun parse(json: String, track: Track): FoundLyrics? {
            val answer = try {
                ApiJson.decodeFromString(LyricsPlusAnswer.serializer(), json)
            } catch (e: SerializationException) {
                throw IOException("LyricsPlus: respuesta inválida", e)
            }
            val lines = answer.lyrics.filter { it.text.isNotBlank() }
            if (lines.isEmpty() || !matches(answer.metadata, lines, track)) return null
            // Sin tiempos (todas en 0) es solo texto.
            if (lines.all { it.time <= 0.0 }) return FoundLyrics(null, lines.joinToString("\n") { it.text.trim() })
            return FoundLyrics(lines.joinToString("\n", transform = ::lrcLine), null)
        }

        private fun matches(metadata: LyricsPlusMetadata, lines: List<LyricsPlusLine>, track: Track): Boolean {
            val reference = RemoteTrack(track.source, "", track.title, track.artist, durationMs = track.durationMs)
            val sameName = metadata.title.isBlank() || TrackMatcher.sameSong(reference, metadata.title, metadata.artist, 0, 0)
            val fits = track.durationMs <= 0 || lines.maxOf { it.time } <= track.durationMs + END_TOLERANCE_MS
            return sameName && fits
        }

        private fun lrcLine(line: LyricsPlusLine): String {
            val words = line.syllabus.filterNot { it.isBackground }
            // Solo si las palabras forman la línea: si falta texto, es mejor la línea entera sin marcas.
            val whole = compact(words.joinToString("") { it.text }) == compact(line.text)
            val body = if (words.isNotEmpty() && whole) words.joinToString("", transform = ::timed) else line.text
            return "[${stamp(line.time)}]${body.replace('\n', ' ').trim()}"
        }

        /** La palabra entre sus marcas de principio y final (si la fuente dice cuánto dura). */
        private fun timed(word: LyricsPlusWord): String {
            val end = if (word.duration > 0) "<${stamp(word.time + word.duration)}>" else ""
            return "<${stamp(word.time)}>${word.text}$end"
        }

        private fun compact(text: String): String = text.filterNot { it.isWhitespace() }

        private fun stamp(ms: Double): String {
            val total = ms.toLong().coerceAtLeast(0)
            return String.format(
                Locale.ROOT,
                "%02d:%02d.%02d",
                total / MS_PER_MINUTE,
                total / MS_PER_SECOND % SECONDS,
                total / MS_PER_HUNDREDTH % HUNDREDTHS,
            )
        }
    }
}

@Serializable
internal data class LyricsPlusAnswer(
    val metadata: LyricsPlusMetadata = LyricsPlusMetadata(),
    val lyrics: List<LyricsPlusLine> = emptyList(),
)

@Serializable
internal data class LyricsPlusMetadata(val title: String = "", val artist: String = "")

@Serializable
internal data class LyricsPlusLine(val time: Double = 0.0, val text: String = "", val syllabus: List<LyricsPlusWord> = emptyList())

@Serializable
internal data class LyricsPlusWord(
    val time: Double = 0.0,
    val duration: Double = 0.0,
    val text: String = "",
    val isBackground: Boolean = false,
)
