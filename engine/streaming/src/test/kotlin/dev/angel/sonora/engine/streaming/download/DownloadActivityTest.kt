package dev.angel.sonora.engine.streaming.download

import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.WorkInfo
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadActivityTest {

    @Test
    fun `everything waits for the charger`() {
        val works = listOf(work(WorkInfo.State.ENQUEUED, charger = true), work(WorkInfo.State.ENQUEUED, charger = true))

        assertEquals(DownloadActivity(running = false, needsWifi = true, needsCharger = true), downloadActivity(works))
    }

    @Test
    fun `one that you asked for does not need the charger`() {
        val works = listOf(work(WorkInfo.State.ENQUEUED, charger = true), work(WorkInfo.State.ENQUEUED, charger = false))

        assertEquals(DownloadActivity(running = false, needsWifi = true, needsCharger = false), downloadActivity(works))
    }

    @Test
    fun `finished ones do not count`() {
        val works = listOf(work(WorkInfo.State.SUCCEEDED, charger = false), work(WorkInfo.State.ENQUEUED, charger = true))

        assertEquals(DownloadActivity(running = false, needsWifi = true, needsCharger = true), downloadActivity(works))
        assertEquals(DownloadActivity(running = false), downloadActivity(emptyList()))
    }

    @Test
    fun `one in progress is enough`() {
        val works = listOf(work(WorkInfo.State.ENQUEUED, charger = true), work(WorkInfo.State.RUNNING, charger = true))

        assertEquals(true, downloadActivity(works).running)
    }

    private fun work(state: WorkInfo.State, charger: Boolean): WorkInfo {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(charger).build()
        return WorkInfo(UUID.randomUUID(), state, emptySet(), constraints = constraints)
    }
}
