package dev.angel.sonora.core.data.quality

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.os.Process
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
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class JobQualityReviewWorkTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val jobs = context.getSystemService(JobScheduler::class.java)
    private val request = ReviewRequest(context)
    private val work = newWork()

    /** Otro es como volver a abrir la app. */
    private fun newWork() = JobQualityReviewWork(context, request)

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
    fun `one left from before the app was opened goes on, it is not paused`() = runTest {
        assertEquals(WorkPhase.STOPPED, work.phase.first())

        newWork().schedule(wifiOnly = true)

        assertEquals(WorkPhase.WAITING, newWork().phase.first())
    }

    @Test
    fun `when the phone closes the app and drops the job, it is not paused and opening the app goes on`() = runTest {
        request.start()
        work.schedule(wifiOnly = true)
        work.started()
        jobs.cancelAll()

        val reopened = newWork()
        assertEquals(WorkPhase.WAITING, reopened.phase.first())
        reopened.resume(wifiOnly = true)

        assertEquals(true, jobs.getPendingJob(JobQualityReviewWork.JOB_ID)?.isUserInitiated)
    }

    @Test
    fun `opening the app does not start again the one that is running`() = runTest {
        work.schedule(wifiOnly = true)
        work.started()

        work.resume(wifiOnly = true)

        assertEquals(WorkPhase.RUNNING, work.phase.first())
    }

    @Test
    fun `one Android cut goes on as soon as the app is opened`() = runTest {
        work.schedule(wifiOnly = true)
        work.started()
        work.cut()

        work.resume(wifiOnly = true)

        assertEquals(WorkPhase.WAITING, work.phase.first())
    }

    @Test
    fun `pages that stopped answering are left to rest even if the app is opened again`() = runTest {
        work.schedule(wifiOnly = true)
        work.started()
        work.ended(done = false)

        val reopened = newWork()
        reopened.resume(wifiOnly = true)

        assertEquals(WorkPhase.RESTING, reopened.phase.first())
    }

    @Test
    fun `if nothing answered with the app out of sight it goes on at once`() = runTest {
        work.schedule(wifiOnly = true)
        work.started()
        val hidden = ActivityManager.RunningAppProcessInfo().apply {
            pid = Process.myPid()
            importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE
        }
        shadowOf(context.getSystemService(ActivityManager::class.java)).setProcesses(listOf(hidden))
        work.ended(done = false)

        work.resume(wifiOnly = true)

        assertEquals(WorkPhase.WAITING, work.phase.first())
    }

    @Test
    fun `finishing leaves nothing pending`() = runTest {
        work.schedule(wifiOnly = true)
        work.started()
        work.ended(done = true)

        assertEquals(WorkPhase.STOPPED, work.phase.first())
    }

    @Test
    fun `no download can ever take its number`() {
        assertFalse(JobQualityReviewWork.JOB_ID in WORK_MANAGER_JOB_IDS)
    }
}
