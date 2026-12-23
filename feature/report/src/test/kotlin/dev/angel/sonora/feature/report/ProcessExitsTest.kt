package dev.angel.sonora.feature.report

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun exit(atMs: Long, code: Int, music: String?, process: String = "principal") = ProcessExits.Exit(
        atMs = atMs, code = code, reason = "", detail = null, importance = "", music = music, memoryMb = 0, process = process,
        serious = false,
    )

    @Test
    fun `a cut while playing is the newest kill from outside with the music on, after the last one already told`() {
        val exits = listOf(
            exit(100, ApplicationExitInfo.REASON_SIGNALED, "sonando · youtube · 3 en cola"),
            exit(200, ApplicationExitInfo.REASON_USER_STOPPED, "esperando a cargar · youtube · 3 en cola"),
            exit(300, ApplicationExitInfo.REASON_SIGNALED, "en pausa · youtube · 3 en cola"),
            exit(400, ApplicationExitInfo.REASON_CRASH, "sonando · teléfono · 1 en cola"),
            exit(500, ApplicationExitInfo.REASON_SIGNALED, "sonando · youtube · 3 en cola", process = ":video"),
            exit(600, ApplicationExitInfo.REASON_EXIT_SELF, "sonando · youtube · 3 en cola"),
        )

        assertEquals(200L, ProcessExits.cutWhilePlaying(exits, sinceMs = 0)?.atMs)
        assertNull(ProcessExits.cutWhilePlaying(exits, sinceMs = 200))
        assertNull(ProcessExits.cutWhilePlaying(listOf(exit(700, ApplicationExitInfo.REASON_LOW_MEMORY, null)), sinceMs = 0))
    }

    @Test
    fun `every way of closing has its code and leaving on purpose has none`() {
        val expected = mapOf(
            exit(1, ApplicationExitInfo.REASON_CRASH, "sonando · youtube") to ErrorCode.APP_CRASH,
            exit(1, ApplicationExitInfo.REASON_CRASH_NATIVE, null) to ErrorCode.APP_NATIVE_CRASH,
            exit(1, ApplicationExitInfo.REASON_ANR, null) to ErrorCode.APP_FROZEN,
            exit(1, ApplicationExitInfo.REASON_LOW_MEMORY, "sonando · youtube") to ErrorCode.APP_CUT_WHILE_PLAYING,
            exit(1, ApplicationExitInfo.REASON_LOW_MEMORY, "en pausa · youtube") to ErrorCode.APP_KILLED_BY_MEMORY,
            exit(1, ApplicationExitInfo.REASON_USER_REQUESTED, null) to null,
            exit(1, ApplicationExitInfo.REASON_PACKAGE_UPDATED, null) to null,
        )
        expected.forEach { (exit, code) -> assertEquals("${exit.code}", code, ProcessExits.errorCode(exit)) }
    }
}
