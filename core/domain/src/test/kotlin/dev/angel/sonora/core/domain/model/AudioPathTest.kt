package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioPathTest {
    private val hiRes = track("audio/flac", bitDepth = 24, sampleRateHz = 96_000)
    private val opus = track("audio/webm; codecs=opus", bitrateKbps = 64)
    private val sent = SentAudio(sampleRateHz = 96_000, bitsPerSample = 24)
    private val aac = BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16)
    private val ldac = BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24, 990)

    @Test
    fun `a song goes as is when the output works at its rate, and converted when it does not`() {
        val speaker = AudioRoute(AudioOutput.SPEAKER, mixerRateHz = 48_000)
        val converted = AudioPath.of(hiRes, sent, speaker)
        assertEquals(PhoneStep.CONVERTED, converted.step)
        assertEquals("a la frecuencia a la que sale de verdad", 48_000, converted.sampleRateHz)

        assertEquals(PhoneStep.AS_IS, AudioPath.of(hiRes, sent, speaker.copy(mixerRateHz = 96_000)).step)
        assertEquals("sin saberlo no se acusa a Android", PhoneStep.AS_IS, AudioPath.of(hiRes, sent, speaker.copy(mixerRateHz = null)).step)
    }

    @Test
    fun `bit by bit to a USB DAC, or compressed to the chip, there is no mixer`() {
        val usb = AudioRoute(AudioOutput.USB, bitPerfect = true, mixerRateHz = 48_000)
        assertEquals(PhoneStep.BIT_PERFECT, AudioPath.of(hiRes, sent, usb).step)
        val chip = AudioPath.of(opus, SentAudio(48_000, compressed = true), AudioRoute(AudioOutput.SPEAKER, mixerRateHz = 44_100))
        assertEquals(PhoneStep.TO_THE_CHIP, chip.step)
        assertEquals(48_000, chip.sampleRateHz)
    }

    @Test
    fun `a 16 bit song does not gain bits on the way, and nothing is said before it plays`() {
        val cd = track("audio/flac", bitDepth = 16, sampleRateHz = 44_100)
        assertEquals(16, AudioPath.of(cd, SentAudio(44_100, bitsPerSample = 24), AudioRoute()).bitsPerSample)
        assertNull("en una comprimida no dicen nada", AudioPath.of(opus, SentAudio(48_000, bitsPerSample = 16), AudioRoute()).bitsPerSample)
        assertNull(AudioPath.of(cd, null, AudioRoute()).step)
    }

    @Test
    fun `the song is what limits only below high quality`() {
        assertTrue(AudioPath.of(opus, sent, AudioRoute()).songLimits)
        assertFalse(AudioPath.of(track("audio/mpeg", bitrateKbps = 320), sent, AudioRoute()).songLimits)
        assertFalse(AudioPath.of(hiRes, sent, AudioRoute()).songLimits)
        assertFalse("todavía no se sabe su calidad", AudioPath.of(track("audio/webm; codecs=opus"), sent, AudioRoute()).songLimits)
    }

    @Test
    fun `the advice for the headphones goes from what is missing to all good`() {
        val route = AudioRoute(AudioOutput.BLUETOOTH, headphones = headphones(inUse = null))
        assertEquals(HeadphonesAdvice.ALLOW, advice(route.copy(codecsNeedPermission = true)))
        assertEquals(HeadphonesAdvice.LINK, advice(route.copy(link = HeadphonesLink.AVAILABLE)))
        assertNull("vinculados y todavía sin respuesta", advice(route.copy(link = HeadphonesLink.LINKED)))

        val linked = route.copy(link = HeadphonesLink.LINKED)
        assertEquals(HeadphonesAdvice.USE_BEST, advice(linked.copy(headphones = headphones(aac, ldac, aac))))
        assertEquals(HeadphonesAdvice.ALL_GOOD, advice(linked.copy(headphones = headphones(ldac, ldac, aac))))
        assertEquals(HeadphonesAdvice.ALL_GOOD, advice(linked.copy(headphones = headphones(aac, aac))))
    }

    @Test
    fun `headphones already on LDAC are not asked to be linked`() {
        val route = AudioRoute(AudioOutput.BLUETOOTH, headphones = headphones(ldac, ldac), link = HeadphonesLink.AVAILABLE)
        assertEquals(HeadphonesAdvice.ALL_GOOD, advice(route))
    }

    @Test
    fun `Sony headphones that hide their LDAC are told where to turn it on, only with lossless songs`() {
        val sony = headphones(aac, aac).copy(name = "WF-1000XM6")
        val route = AudioRoute(AudioOutput.BLUETOOTH, headphones = sony, link = HeadphonesLink.LINKED)
        assertEquals(HeadphonesAdvice.TURN_ON_LDAC, advice(route))
        assertEquals(HeadphonesAdvice.ALL_GOOD, AudioPath.of(opus, sent, route).advice)
        assertEquals("esos no traen LDAC", HeadphonesAdvice.ALL_GOOD, advice(route.copy(headphones = sony.copy(name = "WF-1000XM3"))))
    }

    @Test
    fun `over LE Audio there is no LDAC to ask for`() {
        val sony = headphones(BluetoothCodec(BluetoothCodecKind.LC3)).copy(name = "WF-1000XM6")
        val route = AudioRoute(AudioOutput.BLUETOOTH, headphones = sony, leAudio = true)
        assertEquals(HeadphonesAdvice.LEAVE_LE_AUDIO, advice(route))
        assertNull(advice(route.copy(headphones = sony.copy(name = "Otros"))))
    }

    @Test
    fun `without Bluetooth headphones there is no advice`() = assertNull(advice(AudioRoute(AudioOutput.SPEAKER)))

    private fun advice(route: AudioRoute) = AudioPath.of(hiRes, sent, route).advice

    private fun headphones(inUse: BluetoothCodec?, vararg capabilities: BluetoothCodec) =
        Headphones("id", "Audífonos", inUse, capabilities.toList(), seenAtMs = 0, connected = true)

    private fun track(mime: String, bitDepth: Int? = null, sampleRateHz: Int? = null, bitrateKbps: Int? = null) = Track(
        id = TrackId(1),
        source = TrackSource.LOCAL,
        uri = "content://1",
        title = "Canción",
        artist = "Artista",
        album = "",
        albumId = null,
        durationMs = 1_000,
        trackNumber = null,
        year = null,
        genre = null,
        folder = null,
        mimeType = mime,
        bitrateKbps = bitrateKbps,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        sizeBytes = null,
        artworkUri = null,
        dateAddedEpochSec = 0,
        liked = false,
    )
}
