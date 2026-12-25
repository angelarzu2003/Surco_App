package dev.angel.sonora.core.domain.model

import kotlin.system.measureTimeMillis
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Títulos, artistas, letras y enlaces llegan de internet, de archivos y de textos compartidos: ninguno, por raro que sea,
 * debe trabar la app. Cada función se prueba con textos largos hechos para que una expresión regular se quede dando vueltas.
 */
class HostileTextTest {

    /** Uno por línea: lo que se repite cientos de veces. */
    private val pieces = """
        (
        [
        )
        ]
        -
        _
        _1
        (1)
        ft.
        1
        a
        aA
        「
        &
        ,
        .
        www.
        mp3
        audio-
        vevo
        <00:00.00>
        [00:00.00]
        [offset:
        «
        https://
        surco://lista/
        youtube.com/watch?&
        v=
        "
        ;
        é
    """.trimIndent().lines() +
        listOf(" ", "\t", "\n", "- ", " - ", " x ", " by ", " feat. ", "a ", "1 ", "(official ", "video ", "\",\"", "\u0301")

    private fun texts(): List<String> = pieces.flatMap { piece ->
        val body = piece.repeat(LENGTH / piece.length + 1).take(LENGTH)
        // El final distinto obliga a la expresión a volver sobre sus pasos.
        listOf(body, "a$body!", "$body$", "x (${body}y")
    }

    private val functions: Map<String, (String) -> Any?> = mapOf(
        "cleanTitle" to { SongNames.cleanTitle(it) },
        "cleanArtist" to { SongNames.cleanArtist(it) },
        "variants" to { SongNames.variants(it, it) },
        "titleOnly" to { SongNames.titleOnly("", it) },
        "isMessy" to { SongNames.isMessy(it, it) },
        "isSong" to { SongNames.isSong(it, 200_000) },
        "searchQuery" to { SongNames.searchQuery(it, it) },
        "words" to { SongNames.words(it) },
        "youtubeIds" to { SongNames.youtubeIds(it) },
        "isBy" to { ArtistMatch.isBy("joji", it) },
        "artistKey" to { ArtistNames.key(it) },
        "score" to { SearchRelevance.score("glimpse of us", it, it) },
        "rank" to { text -> SearchRelevance.rank(listOf(text), "glimpse of us", { it }, { it }) },
        "focus" to { text -> SearchRelevance.focus("joji glimpse", listOf(text, "Glimpse"), { it }, { it }) },
        "filter" to { SongFilter.isSong(it, 200_000) },
        "lrc" to { LrcParser.parse(it) },
        "shared" to { SharedMusic.parse(it) },
        "playlistFile" to { PlaylistFiles.parse(it, "lista.m3u") },
        "playlistCsv" to { PlaylistFiles.parse("title,artist\n$it", "lista.csv") },
        "videoId" to { VideoLinks.videoId(it) },
        "folder" to { FolderSelection.looksLikeNonMusic(it) },
        "artwork" to { ArtworkUrls.candidates("https://i.ytimg.com/vi/$it") },
        "replayGain" to { ReplayGain.parse("REPLAYGAIN_TRACK_GAIN", it) },
    )

    @Test
    fun `no text keeps the app busy`() {
        val slow = mutableListOf<String>()
        functions.forEach { (name, function) ->
            var worst = 0L
            var with = ""
            texts().forEach { text ->
                val ms = measureTimeMillis { function(text) }
                if (ms > worst) {
                    worst = ms
                    with = text.take(12)
                }
            }
            if (worst > LIMIT_MS) slow += "$name $worst ms «$with»"
        }
        assertTrue("tardan demasiado: $slow", slow.isEmpty())
    }

    private companion object {
        /** Con 1.000 la más lenta tarda 0,2 s (24/12/2026); así la prueba entera dura un par de segundos. */
        const val LENGTH = 400
        const val LIMIT_MS = 1_000L
    }
}
