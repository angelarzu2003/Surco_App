package dev.angel.sonora.core.domain.model

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecapCalculatorTest {

    private val zone = ZoneId.of("America/Mexico_City")
    private val october = RecapPeriod(2026, 10)

    private fun at(day: Int, hour: Int, month: Int = 10) =
        LocalDateTime.of(2026, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun event(
        track: Long,
        startedAt: Long,
        listenedMs: Long = 180_000,
        fraction: Float = 1f,
        artist: String = "Faros",
        genre: String? = "Rock",
        bpm: Float? = null,
    ) = RecapEvent(track, startedAt, listenedMs, fraction, artist, genre, bpm)

    @Test
    fun `the year knows its favorite month and the longest run of days`() {
        val year = RecapPeriod(2026)
        val events = listOf(
            // Tres días seguidos en octubre (el 31 cruza la medianoche local, sigue contando como día 31).
            event(1, at(29, 22)),
            event(2, at(30, 9)),
            event(3, at(31, 23)),
            // Un salto: el 2 de noviembre no sigue la racha.
            event(1, at(2, 10, month = 11)),
            // Mucho tiempo en marzo: el mes favorito va por minutos, no por escuchas.
            event(4, at(5, 12, month = 3), listenedMs = 30 * 60_000),
            // Saltada enseguida: suma minutos, pero no cuenta como día escuchado.
            event(5, at(6, 12, month = 3), listenedMs = 5_000, fraction = 0.02f),
        )
        val stats = RecapCalculator.compute(events, emptyMap(), year.range(zone), zone)
        assertEquals(3, stats.favoriteMonth)
        assertEquals(3, stats.longestStreakDays)
        assertEquals(0, RecapCalculator.longestStreak(emptyList()))
    }

    @Test
    fun `months cover local midnight to midnight and a year is the twelve months`() {
        val range = october.range(zone)
        assertTrue(at(1, 0) in range)
        assertTrue(at(31, 23) in range)
        assertTrue(at(1, 0, month = 11) !in range)
        assertEquals(RecapPeriod(2026).range(zone).first, RecapPeriod(2026, 1).range(zone).first)
        assertEquals(RecapPeriod(2026, 10), RecapPeriod.of(at(15, 12), zone))
    }

    @Test
    fun `quick skips add minutes but do not count as plays`() {
        val events = listOf(
            event(1, at(2, 10)),
            event(1, at(3, 10)),
            event(2, at(4, 10), listenedMs = 5_000, fraction = 0.02f),
            event(3, at(5, 10), listenedMs = 40_000, fraction = 0.2f),
        )
        val stats = RecapCalculator.compute(events, emptyMap(), october.range(zone), zone)
        assertEquals(3, stats.plays)
        assertEquals((180_000L * 2 + 5_000 + 40_000) / 60_000, stats.minutes)
        assertEquals(2, stats.distinctTracks)
        assertEquals(listOf(1L, 3L), stats.topTracks.map { it.first })
    }

    @Test
    fun `minutes are what really played, never more than the song and nothing imported`() {
        val events = listOf(
            // El reproductor se quedó "sonando" 9 horas con una canción de 3 minutos: cuenta 3.
            RecapEvent(1, at(2, 10), 9 * 3_600_000L, 1f, "Faros", "Rock", null, durationMs = 180_000),
            // Sin duración conocida: como mucho 30 minutos.
            RecapEvent(2, at(3, 10), 5 * 3_600_000L, 1f, "Faros", "Rock", null),
            // Importada de YouTube Music: es una escucha, pero sus minutos no se conocen.
            RecapEvent(3, at(4, 10), 126_000, 0.6f, "Ruta", "Pop", null, durationMs = 210_000, imported = true),
        )
        val stats = RecapCalculator.compute(events, emptyMap(), october.range(zone), zone)
        assertEquals(3L + 30L, stats.minutes)
        assertEquals(3, stats.plays)
        assertEquals(0L, stats.topArtists.first { it.name == "Ruta" }.minutes)
    }

    @Test
    fun `with only imported plays the favorite hour and month are the ones with more plays`() {
        fun imported(track: Long, at: Long) = event(track, at, listenedMs = 0).copy(imported = true)
        val events = listOf(imported(1, at(2, 8, month = 3)), imported(1, at(3, 21)), imported(2, at(4, 21)))
        val stats = RecapCalculator.compute(events, emptyMap(), RecapPeriod(2026).range(zone), zone)
        assertEquals(0L, stats.minutes)
        assertEquals(21, stats.favoriteHour)
        assertEquals(10, stats.favoriteMonth)
    }

    @Test
    fun `the cover of the top artist is one of their songs even if none is in the top songs`() {
        // Faros suena más que nadie, pero repartida en seis canciones: ninguna llega a las cinco más escuchadas.
        val faros = (1L..6L).map { event(it, at(2, it.toInt()), artist = "Faros") }
        val others = (11L..15L).flatMap { id -> List(2) { event(id, at(3, it + 1), artist = "Artista $id") } }
        val stats = RecapCalculator.compute(faros + others, emptyMap(), october.range(zone), zone)

        assertEquals("Faros", stats.topArtists.first().name)
        assertTrue(stats.topTracks.none { it.first in 1L..6L })
        assertTrue(stats.topArtistTrack in 1L..6L)
    }

    @Test
    fun `top artists and genres rank by plays and genres merge spelling and split lists`() {
        val events = listOf(
            event(1, at(2, 10), artist = "Faros", genre = "Rock; Pop"),
            event(2, at(2, 11), artist = "Faros", genre = "rock"),
            event(3, at(2, 12), artist = "Ruta", genre = "Hip-Hop/Rap"),
            event(4, at(2, 13), artist = "", genre = null),
        )
        val stats = RecapCalculator.compute(events, emptyMap(), october.range(zone), zone)
        assertEquals(listOf("Faros", "Ruta"), stats.topArtists.map { it.name })
        assertEquals(2, stats.distinctArtists)
        assertEquals("Rock", stats.topGenres.first().name)
        assertEquals(2, stats.topGenres.first().plays)
        assertTrue(stats.topGenres.any { it.name == "Hip-Hop/Rap" })
        assertTrue(stats.topGenres.any { it.name == "Pop" })
    }

    @Test
    fun `favourite hour, weighted bpm and the discovery come from this period only`() {
        val events = listOf(
            event(1, at(2, 22), listenedMs = 240_000, bpm = 120f),
            event(1, at(3, 22), listenedMs = 240_000, bpm = 120f),
            event(2, at(4, 8), listenedMs = 120_000, bpm = 90f),
            event(9, at(20, 9, month = 9)),
        )
        // La 2 se escuchó por primera vez en octubre; la 1 ya sonaba desde antes.
        val firstPlays = mapOf(2L to at(4, 8))
        val stats = RecapCalculator.compute(events, firstPlays, october.range(zone), zone)
        assertEquals(22, stats.favoriteHour)
        assertEquals((120.0 * 480_000 + 90.0 * 120_000) / 600_000, stats.averageBpm!!.toDouble(), 1e-3)
        assertEquals(2L, stats.discovery?.first)
        assertEquals(1, stats.newTracks)
        assertEquals(3, stats.plays)
    }

    @Test
    fun `an empty period has no averages`() {
        val stats = RecapCalculator.compute(emptyList(), emptyMap(), october.range(zone), zone)
        assertEquals(0, stats.plays)
        assertNull(stats.averageBpm)
        assertNull(stats.favoriteHour)
        assertNull(stats.discovery)
    }
}
