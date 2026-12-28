package dev.angel.sonora.feature.report

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTextTest {

    @After
    fun tearDown() = ReportTrail.clear()

    @Test
    fun `routes are named by the most specific screen`() {
        assertEquals(Screen.FOLDERS, Screen.of("settings/folders"))
        assertEquals(Screen.SETTINGS, Screen.of("settings"))
        assertEquals(Screen.DOWNLOADED, Screen.of("downloads/list"))
        assertEquals(Screen.IMPROVE_QUALITY, Screen.of("downloads/quality"))
        assertEquals(Screen.VIDEOS, Screen.of("videos/history"))
        assertEquals(Screen.COLLECTION, Screen.of("collection/{type}?value={value}"))
        assertEquals(Screen.ONLINE_ALBUM, Screen.of("online-album?url={url}"))
        assertEquals(Screen.OTHER, Screen.of("algo-nuevo"))
    }

    @Test
    fun `the trail keeps the last screens without repeating one in a row and skips the report itself`() {
        listOf("home", "home", "search", "player", "report", "settings").forEach { ReportTrail.visit(it, atMs = 0) }
        assertEquals(listOf(Screen.SETTINGS, Screen.PLAYER, Screen.SEARCH, Screen.HOME), ReportTrail.recent().map { it.screen })
    }

    @Test
    fun `the mail says what happened, where, with which song and the code`() {
        val draft = ReportDraft(
            code = "SR-ABC123",
            kind = ReportKind.NOT_PLAYING,
            kindLabel = "No suena o se salta",
            screen = Screen.PLAYER,
            screenLabel = "Reproductor",
            trail = listOf("Inicio", "Búsqueda"),
            song = ReportSong("Luz de neón", "Faros", "sonora://youtube/abc", "NEWPIPE", "audio/webm · 131 kbps"),
            description = "Se quedó cargando",
            appVersion = "2.0.2-exp",
            device = "vivo V2207",
            android = "14",
        )
        assertEquals("Surco 2.0.2-exp · No suena o se salta · Reproductor · SR-ABC123", ReportText.subject(draft))
        val body = ReportText.body(draft, ReportLabels("Problema", "Dónde", "Antes pasó por", "Canción", "Lo que cuenta", "Código"))
        assertTrue(body.contains("Dónde: Reproductor"))
        assertTrue(body.contains("Antes pasó por: Inicio → Búsqueda"))
        assertTrue(body.contains("Luz de neón — Faros"))
        assertTrue(body.contains("NEWPIPE"))
        assertTrue(body.contains("Se quedó cargando"))
        assertTrue(body.contains("Código: SR-ABC123"))
    }

    @Test
    fun `codes are short and different over time`() {
        val first = ReportText.newCode(1_000_000)
        assertTrue(first.matches(Regex("SR-[0-9A-Z]{1,6}")))
        assertTrue(first != ReportText.newCode(2_000_000))
    }
}
