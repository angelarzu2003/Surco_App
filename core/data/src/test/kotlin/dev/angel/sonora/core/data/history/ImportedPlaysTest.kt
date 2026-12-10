package dev.angel.sonora.core.data.history

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.testing.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportedPlaysTest : DatabaseTest() {

    @Test
    fun `imported plays count as half listens and importing the same file again adds nothing`() = runTest {
        val (a, b) = seed(entity("1"), entity("2"))
        val plays = listOf(
            ImportedPlay(a.id, 1_000L, durationMs = 200_000),
            ImportedPlay(a.id, 2_000L),
            ImportedPlay(b.id, 1_000L),
            ImportedPlay(b.id, 1_000L),
        )
        assertEquals(3, history.importPlays(plays))
        assertEquals(0, history.importPlays(plays))

        val saved = db.signalDao().recentPlayEvents(10).sortedWith(compareBy({ it.trackId }, { it.startedAt }))
        assertEquals(3, saved.size)
        assertEquals(listOf(0.6f, 0.6f, 0.6f), saved.map { it.fraction })
        // Con duración se usa la real; sin ella, la de una canción típica (si no, la escucha no contaría).
        assertEquals(listOf(120_000L, 126_000L, 126_000L), saved.map { it.listenedMs })
        assertEquals(setOf("STOPPED"), saved.map { it.endReason }.toSet())
        assertEquals(setOf("IMPORTED"), saved.map { it.origin }.toSet())
    }

    @Test
    fun `nothing is imported while the history is paused`() = runTest {
        val (a) = seed(entity("1"))
        val settings = FakeSettingsRepository()
        settings.current.update { it.copy(recommendations = it.recommendations.copy(historyPaused = true)) }
        val paused = RoomPlaybackHistoryRepository(db.signalDao(), settings, Dispatchers.IO)
        assertEquals(0, paused.importPlays(listOf(ImportedPlay(a.id, 1_000L))))
        assertEquals(0, db.signalDao().playEventCount())
    }
}
