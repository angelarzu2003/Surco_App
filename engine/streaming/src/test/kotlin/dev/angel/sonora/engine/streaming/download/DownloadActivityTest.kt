package dev.angel.sonora.engine.streaming.download

import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.WorkInfo
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.streaming.DownloadActivity
import dev.angel.sonora.core.domain.streaming.FormatRequest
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

    @Test
    fun `a chosen format is known while it waits, runs or fails`() {
        val works = listOf(
            asked(1, WorkInfo.State.ENQUEUED),
            asked(2, WorkInfo.State.RUNNING),
            asked(3, WorkInfo.State.FAILED),
            asked(4, WorkInfo.State.SUCCEEDED),
            asked(5, WorkInfo.State.CANCELLED),
        )

        assertEquals(
            listOf(
                FormatRequest(TrackId(1), FLAC, bitrateKbps = null, bitDepth = 24),
                FormatRequest(TrackId(2), FLAC, bitrateKbps = null, bitDepth = 24, running = true),
                FormatRequest(TrackId(3), FLAC, bitrateKbps = null, bitDepth = 24, failed = true),
            ),
            formatRequests(works),
        )
    }

    @Test
    fun `a download without a chosen format is not a format request`() {
        val order = DownloadOrder.of(1, automatic = false, preferred = null)
        val plain = WorkInfo(UUID.randomUUID(), WorkInfo.State.RUNNING, order.tags().toSet())
        val old = WorkInfo(UUID.randomUUID(), WorkInfo.State.RUNNING, emptySet())

        assertEquals(emptyList<FormatRequest>(), formatRequests(listOf(plain, old)))
    }

    private fun asked(id: Long, state: WorkInfo.State): WorkInfo {
        val format = StreamCandidate(ProviderId.JAMENDO, "https://a.example/$id", FLAC, bitDepth = 24)
        return WorkInfo(UUID.randomUUID(), state, DownloadOrder.of(id, automatic = false, preferred = format).tags().toSet())
    }

    private fun work(state: WorkInfo.State, charger: Boolean): WorkInfo {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresCharging(charger).build()
        return WorkInfo(UUID.randomUUID(), state, emptySet(), constraints = constraints)
    }

    private companion object {
        const val FLAC = "audio/flac"
    }
}
