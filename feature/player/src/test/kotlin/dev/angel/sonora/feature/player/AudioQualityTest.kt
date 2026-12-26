package dev.angel.sonora.feature.player

import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Authenticity
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.BluetoothCodecKind
import dev.angel.sonora.core.domain.model.Headphones
import dev.angel.sonora.core.domain.model.HeadphonesLink
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.SentAudio
import dev.angel.sonora.core.domain.playback.BROWSER_DEVICE
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.component.rememberHeadphonesAccess
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h891dp")
class AudioQualityTest {

    @get:Rule
    val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val hiRes = testTrack(1, bitDepth = 24, sampleRateHz = 96_000)
    private val compressed = testTrack(2, mimeType = "audio/mpeg", bitDepth = null, bitrateKbps = 128)
    private val ldac = BluetoothCodec(BluetoothCodecKind.LDAC, 96_000, 24, 990)
    private val aac = BluetoothCodec(BluetoothCodecKind.AAC, 44_100, 16)

    @Test
    fun `a Hi-Res song on LDAC shows the whole way to the ears, and that nothing could be better`() {
        show(PlayingAudio(hiRes, sent = SentAudio(96_000, 24), route = bluetooth(ldac).copy(mixerRateHz = 96_000)))
        titled("Hi-Res")
        shown("Alta resolución")
        shown("Canción: Hi-Res", "FLAC · 24-bit / 96 kHz", "Este teléfono · 9")
        shown("Teléfono: ${Build.MODEL}", "24-bit / 96 kHz · sin cambios")
        shown("Salida: WF-1000XM6", "LDAC · 24-bit / 96 kHz · 990 kbps")
        shown("Tus audífonos están usando lo mejor que pueden.")
    }

    @Test
    fun `a lossless recording with less detail than a CD does not claim to be one`() {
        show(PlayingAudio(testTrack(3, bitDepth = 16, sampleRateHz = 22_050)))
        titled("Sin pérdida")
        shown("Por debajo de un CD", "se grabó con menos detalle")
        compose.onNodeWithText("Calidad de CD").assertDoesNotExist()
    }

    @Test
    fun `it says what the phone does to the song`() {
        val route = AudioRoute(AudioOutput.SPEAKER, deviceName = Build.MODEL, mixerRateHz = 48_000)
        show(PlayingAudio(hiRes, sent = SentAudio(96_000, 24, equalizer = true), route = route))
        shown("Android la pasa de 96 a 48 kHz · con ecualizador", "Salida: Altavoz del teléfono")
    }

    @Test
    fun `a compressed song is the one that limits, and offers to look for a better one`() {
        show(PlayingAudio(compressed, route = bluetooth(ldac)))
        titled("Baja")
        shown("Calidad baja", "MP3 · 128 kbps · 44", "Se ve cuando la canción suena")
        compose.onNodeWithText("Tus audífonos están usando lo mejor que pueden.").assertDoesNotExist()
        compose.onNodeWithText("Buscar más calidades").performScrollTo().performClick()
        assertEquals(listOf("buscar"), calls)
    }

    @Test
    fun `linked headphones below their best can be asked for it from here`() {
        show(PlayingAudio(hiRes, route = bluetooth(aac)))
        compose.onNodeWithText("Usar LDAC").performScrollTo().performClick()
        assertEquals(listOf("pedir códec"), calls)
    }

    @Test
    fun `a file that looks converted from an MP3 is told apart`() {
        show(PlayingAudio(hiRes, authenticity = AuthenticityCheck(Authenticity.FROM_LOW_BITRATE_MP3, 16_000f)))
        shown("posible conversión desde un MP3 de 128 kbps")
    }

    @Test
    fun `while casting the phone only sends the file`() {
        show(PlayingAudio(hiRes, route = bluetooth(aac), castTo = BROWSER_DEVICE))
        shown("Salida: Navegador de la Xbox o la tele", "Transmitida por tu Wi-Fi")
        compose.onNodeWithText("Teléfono: ", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Usar LDAC").assertDoesNotExist()
    }

    @Test
    fun `the better the quality, the more bars the wave has, from end to end`() {
        val bars = (QualityLevel.entries - QualityLevel.UNKNOWN).reversed().map(::waveBars)
        assertEquals(bars.sorted().distinct(), bars)
        bars.map(::waveHeights).forEach { heights ->
            assertTrue(heights.all { it in 0f..1f })
            assertEquals("es simétrica en las puntas", heights.first(), heights.last())
        }
        assertEquals(1f, waveHeights(bars.last()).max())
    }

    /** El nivel, tal cual: también sale dentro de "Canción: Hi-Res". */
    private fun titled(level: String) = compose.onNodeWithText(level, useUnmergedTree = true).performScrollTo().assertIsDisplayed()

    private fun shown(vararg texts: String) =
        texts.forEach { compose.onNodeWithText(it, substring = true, useUnmergedTree = true).performScrollTo().assertIsDisplayed() }

    private fun bluetooth(inUse: BluetoothCodec) = AudioRoute(
        output = AudioOutput.BLUETOOTH,
        deviceName = "WF-1000XM6",
        headphones = Headphones("id", "WF-1000XM6", inUse, listOf(ldac, aac), seenAtMs = 0, connected = true),
        link = HeadphonesLink.LINKED,
    )

    private fun show(playing: PlayingAudio) = compose.setContent {
        SonoraTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AudioQuality(
                    playing = playing,
                    access = rememberHeadphonesAccess(onAnswer = {}, prepareLink = { null }),
                    onUseBestCodec = { calls += "pedir códec" },
                    onFindBetter = { calls += "buscar" },
                )
            }
        }
    }
}
