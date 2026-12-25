package dev.angel.sonora.core.data.importer

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** El historial de Google Takeout, entrada por entrada: en JSON y en HTML, de cualquier tamaño o cortado. */
class TakeoutHistoryTest {

    private fun entry(id: String, title: String = "Canción") =
        """{"header":"YouTube Music","title":"Has visto $title","titleUrl":"https://music.youtube.com/watch?v=$id",
            "subtitles":[{"name":"Faros - Topic"}],"time":"2024-05-01T10:00:00Z"}"""

    private fun json(text: String) = TakeoutHistory.readJson(text.byteInputStream()).toList()
    private fun html(text: String) = TakeoutHistory.readHtml(text.byteInputStream()).toList()

    @Test
    fun `braces and quotes inside a title do not split the entry`() {
        val plays = json("[" + entry("AAAAAAAAAAA", """Llaves } { y \"comillas\" \\""") + "," + entry("BBBBBBBBBBB") + "]")
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB"), plays.map { it.song.youtubeId })
        assertEquals("""Llaves } { y "comillas" \""", plays.first().song.title)
        assertEquals("Faros", plays.first().song.artist)
    }

    @Test
    fun `a file cut in half or with a broken entry keeps the rest`() {
        val broken = """{"header":"YouTube Music","title":}"""
        val cut = entry("CCCCCCCCCCC").dropLast(40)
        val plays = json("[" + entry("AAAAAAAAAAA") + "," + broken + "," + entry("BBBBBBBBBBB") + "," + cut)
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB"), plays.map { it.song.youtubeId })
    }

    @Test
    fun `a history of more than twenty megabytes is read to the end`() {
        // Casi todo lo del historial son videos de YouTube: ocupan, pero no se guardan.
        val title = "x".repeat(1_000)
        val video = """{"header":"YouTube","title":"Watched $title","titleUrl":"https://www.youtube.com/watch?v=VVVVVVVVVVV"},"""
        val text = "[" + entry("AAAAAAAAAAA") + "," + video.repeat(22_000) + entry("ZZZZZZZZZZZ") + "]"
        assertTrue(text.length > 22 * 1024 * 1024)
        assertEquals(listOf("AAAAAAAAAAA", "ZZZZZZZZZZZ"), json(text).map { it.song.youtubeId })
    }

    private fun box(product: String, content: String) =
        """<div class="outer-cell mdl-cell mdl-cell--12-col mdl-shadow--2dp"><div class="mdl-grid"><div class="header-cell">""" +
            """<p class="mdl-typography--title">$product<br></p></div><div class="content-cell mdl-typography--body-1">$content</div>""" +
            """<div class="content-cell mdl-typography--caption"><b>Productos:</b><br>&emsp;YouTube<br></div></div></div>"""

    @Test
    fun `the html history gives the same songs as the json one`() {
        val page = "<html><head><style>${".mdl{color:red}".repeat(60_000)}</style></head><body><div class=\"mdl-grid\">" +
            box(
                "YouTube Music",
                """Has visto <a href="https://music.youtube.com/watch?v=AAAAAAAAAAA">Rock &amp; Roll &#39;24</a><br>""" +
                    """<a href="https://www.youtube.com/channel/UC1">Faros - Topic</a><br>12 nov 2023, 22:21:43 GMT-06:00<br>""",
            ) +
            box(
                "YouTube",
                """Watched <a href="https://www.youtube.com/watch?v=VVVVVVVVVVV">Un video</a><br>Nov 12, 2023, 1:00:00 PM CST<br>""",
            ) +
            box(
                "YouTube Music",
                """Watched <a href="https://www.youtube.com/watch?v&#61;BBBBBBBBBBB">Sin canal</a><br>Nov 13, 2023, 4:21:43 AM UTC<br>""",
            ) + "</div></body></html>"
        val plays = html(page)
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB"), plays.map { it.song.youtubeId })
        assertEquals(listOf("Rock & Roll '24", "Sin canal"), plays.map { it.song.title })
        assertEquals(listOf("Faros", null), plays.map { it.song.artist })
        val same = Instant.parse("2023-11-13T04:21:43Z").toEpochMilli()
        assertEquals(listOf(same, same), plays.map { it.atMs })
    }

    @Test
    fun `dates are understood in spanish and english, and an unknown one is not made up`() {
        val mexico = ZoneId.of("America/Mexico_City")
        fun utc(text: String) = HistoryDates.parse(text, mexico)?.let { Instant.ofEpochMilli(it).toString() }
        assertEquals("2023-11-13T04:21:43Z", utc("12 nov 2023, 22:21:43 CST"))
        assertEquals("2023-11-13T04:21:43Z", utc("Nov 12, 2023, 10:21:43\u202FPM CST"))
        assertEquals("2024-08-02T06:05:09Z", utc("2 ago. 2024, 12:05:09 a. m."))
        assertEquals("2024-01-05T20:30:00Z", utc("5 de enero de 2024, 21:30 CET"))
        assertEquals("2024-04-03T16:00:01Z", utc("Apr 3, 2024, 9:00:01 AM PDT"))
        listOf("", "12.11.2023", "2023/11/12 22:21:43", "31 feb 2023, 10:00:00", "12 листопада 2023, 22:21:43", "99:99").forEach {
            assertNull(it, utc(it))
        }
    }
}
