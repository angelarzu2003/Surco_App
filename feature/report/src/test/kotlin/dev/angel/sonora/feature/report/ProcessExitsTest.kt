package dev.angel.sonora.feature.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

@RunWith(AndroidJUnit4::class)
class ProcessExitsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `a kill by the system while the music played says so, with the signal and how visible the app was`() {
        val manager = context.getSystemService(ActivityManager::class.java)
        shadowOf(manager).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(context.packageName)
                .setReason(ApplicationExitInfo.REASON_SIGNALED)
                .setStatus(9)
                .setDescription("kill by single-cleaner")
                .setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)
                .setProcessStateSummary("sonando · youtube · 12 en cola".encodeToByteArray())
                .setPss(204_800)
                .setTimestamp(1_000)
                .build(),
        )

        val exit = ProcessExits.recent(context).single()

        assertEquals("terminada por el sistema · señal 9", exit.reason)
        assertEquals("sonando en segundo plano", exit.importance)
        assertEquals("sonando · youtube · 12 en cola", exit.music)
        assertEquals(200, exit.memoryMb)
        assertEquals("principal", exit.process)
        assertFalse(exit.serious)
        val line = ProcessExits.line(exit)
        assertTrue(line, line.contains("kill by single-cleaner") && line.contains("música: sonando"))
    }

    @Test
    fun `a freeze is worth sending to support and the video process is told apart`() {
        val manager = context.getSystemService(ActivityManager::class.java)
        shadowOf(manager).addApplicationExitInfo(
            ApplicationExitInfoBuilder.newBuilder()
                .setProcessName(context.packageName + ":video")
                .setReason(ApplicationExitInfo.REASON_ANR)
                .setImportance(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND)
                .setTimestamp(2_000)
                .build(),
        )

        val exit = ProcessExits.recent(context).single()

        assertEquals("congelada (ANR)", exit.reason)
        assertEquals("en pantalla", exit.importance)
        assertEquals(":video", exit.process)
        assertTrue(exit.serious)
    }
}
