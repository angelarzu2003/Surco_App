package dev.angel.sonora.core.data.quality

import androidx.work.WorkInfo
import dev.angel.sonora.core.domain.streaming.ReviewStatus
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class QualityReviewWorkTest {

    @Test
    fun `the phase tells a first wait from a rest`() {
        assertEquals(WorkPhase.STOPPED, workPhase(emptyList()))
        assertEquals(WorkPhase.STOPPED, workPhase(listOf(work(WorkInfo.State.SUCCEEDED, attempts = 1))))
        assertEquals(WorkPhase.STOPPED, workPhase(listOf(work(WorkInfo.State.CANCELLED, attempts = 1))))
        assertEquals(WorkPhase.WAITING, workPhase(listOf(work(WorkInfo.State.ENQUEUED, attempts = 0))))
        assertEquals(WorkPhase.RUNNING, workPhase(listOf(work(WorkInfo.State.RUNNING, attempts = 1))))
        assertEquals(WorkPhase.RESTING, workPhase(listOf(work(WorkInfo.State.ENQUEUED, attempts = 1))))
    }

    @Test
    fun `waiting is only told when the network is what is missing`() {
        assertEquals(ReviewStatus.RUNNING, reviewStatus(WorkPhase.WAITING, online = true))
        assertEquals(ReviewStatus.WAITING_NETWORK, reviewStatus(WorkPhase.WAITING, online = false))
        assertEquals(ReviewStatus.RESTING, reviewStatus(WorkPhase.RESTING, online = true))
        assertEquals(ReviewStatus.WAITING_NETWORK, reviewStatus(WorkPhase.RESTING, online = false))
        assertEquals(ReviewStatus.RUNNING, reviewStatus(WorkPhase.RUNNING, online = false))
        assertEquals(ReviewStatus.STOPPED, reviewStatus(WorkPhase.STOPPED, online = true))
    }

    private fun work(state: WorkInfo.State, attempts: Int) = WorkInfo(UUID.randomUUID(), state, emptySet(), runAttemptCount = attempts)
}
