package dev.angel.sonora.core.data.quality

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JobQualityReviewWorkTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val work = JobQualityReviewWork(context)

    @Before
    fun setUp() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(context, Configuration.Builder().build())
    }

    @Test
    fun `it is asked for by the user, so Android does not cut it when the phone sleeps`() = runTest {
        work.schedule(wifiOnly = true)

        val job = requireNotNull(jobs.getPendingJob(JobQualityReviewWork.JOB_ID))
        assertTrue(job.isUserInitiated)
        assertTrue("sigue después de reiniciar", job.isPersisted)
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        assertEquals(WorkPhase.WAITING, work.phase.first())
    }

    @Test
    fun `pausing takes it out`() = runTest {
        work.schedule(wifiOnly = false)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, jobs.getPendingJob(JobQualityReviewWork.JOB_ID)?.networkType)

        work.cancel()

        assertNull(jobs.getPendingJob(JobQualityReviewWork.JOB_ID))
        assertEquals(WorkPhase.STOPPED, work.phase.first())
    }

    @Test
    fun `one left from before the app was opened is resting, not new`() = runTest {
        assertEquals(WorkPhase.STOPPED, work.phase.first())

        JobQualityReviewWork(context).schedule(wifiOnly = true)

        assertEquals(WorkPhase.RESTING, JobQualityReviewWork(context).phase.first())
    }

    @Test
    fun `no download can ever take its number`() {
        assertFalse(JobQualityReviewWork.JOB_ID in WORK_MANAGER_JOB_IDS)
    }
}
