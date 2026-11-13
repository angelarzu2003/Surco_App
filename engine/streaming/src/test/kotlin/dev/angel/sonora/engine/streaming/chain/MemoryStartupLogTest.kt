package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.StartupResolution
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryStartupLogTest {

    private val log = MemoryStartupLog()

    private fun play(id: String, soundMs: Long = 500, resolveMs: Long = 120, cache: Boolean = false, cold: Boolean = false) {
        log.resolved(TrackSource.YOUTUBE, id, StartupResolution(ProviderId.NEWPIPE, resolveMs, cache, cold))
        log.playing(TrackSource.YOUTUBE, id, soundMs)
    }

    @Test
    fun `a song that resolved and then played becomes one entry with both times`() = runTest {
        log.resolved(TrackSource.YOUTUBE, "a", StartupResolution(ProviderId.NEWPIPE, 4_200, fromCache = false, cold = true))
        log.playing(TrackSource.YOUTUBE, "a", 5_100)

        val entry = log.recent().single()
        assertEquals("youtube", entry.source)
        assertEquals("newpipe", entry.plan)
        assertEquals(4_200, entry.resolveMs)
        assertEquals(5_100, entry.soundMs)
        assertTrue(entry.cold)
        assertEquals(false, entry.fromCache)
    }

    @Test
    fun `it says whether the start of the audio was already on the phone, once per play`() = runTest {
        log.resolved(TrackSource.YOUTUBE, "a", StartupResolution(ProviderId.NEWPIPE, 1, fromCache = true, cold = false))
        log.audioCached(TrackSource.YOUTUBE, "a", cached = true)
        log.playing(TrackSource.YOUTUBE, "a", 150)
        // La vez siguiente no hereda el dato de la anterior.
        play("a", soundMs = 700)

        assertEquals(listOf(false, true), log.recent().map { it.audioCached })
    }

    @Test
    fun `only the last 20 are kept, newest first`() = runTest {
        repeat(25) { play("id$it", soundMs = it.toLong()) }

        val recent = log.recent()
        assertEquals(MemoryStartupLog.MAX_ENTRIES, recent.size)
        assertEquals((24 downTo 5).map { it.toLong() }, recent.map { it.soundMs })
    }

    @Test
    fun `a song that never played leaves no entry and a play without a resolution is ignored`() = runTest {
        log.resolved(TrackSource.YOUTUBE, "skipped", StartupResolution(ProviderId.NEWPIPE, 300, fromCache = false, cold = false))
        // Una descarga suena sin pasar por la cadena en línea: nada que anotar.
        log.playing(TrackSource.YOUTUBE, "downloaded", 80)

        assertTrue(log.recent().isEmpty())
    }

    @Test
    fun `the latest resolution wins and a resolution is only used once`() = runTest {
        log.resolved(TrackSource.YOUTUBE, "a", StartupResolution(ProviderId.NEWPIPE, 3_000, fromCache = false, cold = true))
        // Después sonó desde la caché de direcciones.
        log.resolved(TrackSource.YOUTUBE, "a", StartupResolution(ProviderId.NEWPIPE, 1, fromCache = true, cold = false))
        log.playing(TrackSource.YOUTUBE, "a", 400)
        log.playing(TrackSource.YOUTUBE, "a", 900)

        val entry = log.recent().single()
        assertEquals(true, entry.fromCache)
        assertEquals(1, entry.resolveMs)
    }

    @Test
    fun `resolutions of different songs do not mix`() = runTest {
        log.resolved(TrackSource.YOUTUBE, "a", StartupResolution(ProviderId.NEWPIPE, 100, fromCache = false, cold = false))
        log.resolved(TrackSource.AUDIUS, "a", StartupResolution(ProviderId.AUDIUS, 200, fromCache = false, cold = false))
        log.playing(TrackSource.AUDIUS, "a", 700)

        val entry = log.recent().single()
        assertEquals("audius", entry.source)
        assertEquals(200, entry.resolveMs)
    }
}
