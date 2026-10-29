package dev.angel.sonora.core.data.history

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.domain.model.TrackId
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomRecapRepositoryTest : DatabaseTest() {

    private val zone = ZoneId.of("America/Mexico_City")
    private val recaps by lazy { RoomRecapRepository(db.recapDao(), db.trackDao(), Dispatchers.IO).also { it.zone = { zone } } }

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) =
        LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    private suspend fun play(id: TrackId, at: Long, listenedMs: Long = 200_000) = history.record(
        PlayEvent(id, at, listenedMs, 200_000, PlayEndReason.COMPLETED, PlayOrigin.MANUAL, AudioOutput.SPEAKER),
    )

    @Test
    fun `periods list months newest first with each year after its months`() = runTest {
        val (a) = seed(entity("1"))
        play(a.id, at(2025, 12, 31, hour = 23))
        play(a.id, at(2026, 2, 1))
        play(a.id, at(2026, 10, 5))
        assertEquals(
            listOf(RecapPeriod(2026, 10), RecapPeriod(2026, 2), RecapPeriod(2026), RecapPeriod(2025, 12), RecapPeriod(2025)),
            recaps.periods(),
        )
    }

    @Test
    fun `a month recap resolves top songs and finds the discovery`() = runTest {
        val (old, fresh) = seed(entity("1", artist = "Faros"), entity("2", artist = "Ruta"))
        play(old.id, at(2026, 9, 10))
        play(old.id, at(2026, 10, 1))
        play(fresh.id, at(2026, 10, 2))
        play(fresh.id, at(2026, 10, 3))
        play(fresh.id, at(2026, 10, 4, hour = 21))

        val recap = recaps.recap(RecapPeriod(2026, 10))
        assertEquals(4, recap.plays)
        assertEquals(listOf(fresh.id, old.id), recap.topTracks.map { it.track.id })
        assertEquals(fresh.id, recap.discovery?.track?.id)
        assertEquals(1, recap.newTracks)
        assertEquals("Ruta", recap.topArtists.first().name)
        assertEquals("Rock", recap.topGenres.single().name)
        assertEquals(12, recap.favoriteHour)

        val year = recaps.recap(RecapPeriod(2026))
        assertEquals(5, year.plays)
        assertEquals(2, year.newTracks)
        assertTrue(recaps.recap(RecapPeriod(2024)).isEmpty)
    }
}
