package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LosslessSourceTest {
    private val song = RemoteTrack(TrackSource.YOUTUBE, "x", "Faros - Luz de neón (Official Video)", "Faros - Topic", durationMs = 200_000)

    private fun copy(title: String = "Luz de Neon", artist: String = "Faros", ms: Long = 201_500, live: Boolean = false) =
        RemoteTrack(TrackSource.JAMENDO, "1", title, artist, durationMs = ms, live = live)

    private fun same(other: RemoteTrack) = TrackMatcher.sameRecording(song, other, 3_000)

    @Test
    fun `the same title, artist and length is the same recording`() {
        assertTrue(same(copy()))
        assertTrue(same(copy(artist = "Faros, Otra Banda")))
    }

    @Test
    fun `other versions, lengths, artists and concerts are not`() {
        assertFalse(same(copy(title = "Luz de neón (Live)")))
        assertFalse(same(copy(title = "Luz de neón remix")))
        assertFalse(same(copy(title = "Luz")))
        assertFalse(same(copy(ms = 204_000)))
        assertFalse(same(copy(ms = 0)))
        assertFalse(same(copy(artist = "")))
        assertFalse(same(copy(artist = "Aros")))
        assertFalse(same(copy(live = true)))
    }

    @Test
    fun `a concert is the same song only as a live version`() {
        assertTrue(TrackMatcher.sameSongLive(song, copy(live = true, ms = 500_000)))
        assertFalse(TrackMatcher.sameSongLive(song, copy(live = false)))
        assertFalse(TrackMatcher.sameSongLive(song, copy(live = true, title = "Otra")))
        assertFalse(TrackMatcher.sameSongLive(song, copy(live = true, artist = "Tributo")))
    }

    @Test
    fun `the header of a real FLAC says its bits and rate`() {
        fun bytes(vararg packed: Int) = "fLaC".toByteArray() + ByteArray(14) + packed.map { it.toByte() } + ByteArray(20)
        assertEquals(FlacHeader(44_100, 16), FlacHeader.parse(bytes(0x0A, 0xC4, 0x42, 0xF0)))
        assertEquals(FlacHeader(96_000, 24), FlacHeader.parse(bytes(0x17, 0x70, 0x03, 0x70)))
        assertNull(FlacHeader.parse("ID3".toByteArray() + ByteArray(40)))
        assertNull(FlacHeader.parse(ByteArray(0)))
    }
}
