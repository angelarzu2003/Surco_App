package dev.angel.sonora.engine.audio

import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.engine.rust.AnalysisException
import dev.angel.sonora.engine.rust.TagEdit
import dev.angel.sonora.engine.rust.analysisVersion
import dev.angel.sonora.engine.rust.analyzeFile
import dev.angel.sonora.engine.rust.embeddingDimensions
import dev.angel.sonora.engine.rust.fingerprintFile
import dev.angel.sonora.engine.rust.writeTagsFile
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** El código Rust de verdad (compilado para esta máquina) llamado desde Kotlin con los enlaces de UniFFI. */
class NativeEngineTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `analyzes a wav written from kotlin`() {
        val wav = folder.newFile("tono.wav").also { writeWav(it, seconds = 8, freq = 440.0) }

        val features = analyzeFile(wav.absolutePath, null)

        assertEquals(44_100u, features.sampleRate)
        assertEquals(9.toUByte(), features.key) // La
        assertEquals(embeddingDimensions().toInt(), features.embedding.size)
        assertEquals(analysisVersion(), features.version)
    }

    @Test
    fun `the extension hint lets a path without extension decode`() {
        val raw = folder.newFile("sin-extension").also { writeWav(it, seconds = 5, freq = 330.0) }
        assertTrue(analyzeFile(raw.absolutePath, "wav").embedding.isNotEmpty())
    }

    @Test
    fun `short and missing files raise typed errors`() {
        val short = folder.newFile("corto.wav").also { writeWav(it, seconds = 1, freq = 440.0) }
        assertThrows(AnalysisException.TooShort::class.java) { analyzeFile(short.absolutePath, null) }
        assertThrows(AnalysisException.Io::class.java) { analyzeFile(File(folder.root, "no.flac").absolutePath, null) }
    }

    @Test
    fun `the acoustic fingerprint is stable and tags are written through the native engine`() {
        val wav = File(folder.root, "huella.wav").also { writeWav(it, seconds = 15, freq = 440.0) }
        val first = fingerprintFile(wav.absolutePath, null)
        assertEquals(first.fingerprint, fingerprintFile(wav.absolutePath, null).fingerprint)
        assertEquals(15u, first.durationS)

        writeTagsFile(wav.absolutePath, TagEdit("Luz de neón", "Faros", "Ruta"))
        // Las etiquetas no cambian el audio: la huella sigue igual.
        assertEquals(first.fingerprint, fingerprintFile(wav.absolutePath, null).fingerprint)
    }

    @Test
    fun `vector space ranks neighbours, clusters and diversifies`() {
        val a = (0 until 6).map { floatArrayOf(1f + it * 0.01f, 0.9f, 0f, 0.1f) }
        val b = (0 until 6).map { floatArrayOf(0f, 0.1f, 1f + it * 0.01f, 0.9f) }
        NativeVectorEngine(EngineLock(FakeDeviceIntegrity())).index(a + b).use { space ->
            assertEquals(12, space.size)
            val scores = space.scores(space.vector(0))
            assertTrue(scores[1] > scores[8])
            val clusters = space.cluster(IntArray(12) { it }, FloatArray(12) { 1f }, 2, 4, 1)
            assertEquals(2, clusters.centroids.size)
            assertEquals(clusters.assignments[0], clusters.assignments[5])
            val picked = space.mmr(IntArray(12) { it }, FloatArray(12) { if (it < 6) 0.9f else 0.7f }, 0.5f, 2)
            assertTrue(picked[0] < 6 && picked[1] >= 6)
        }
    }

    @Test
    fun `mime types give symphonia a format hint`() {
        assertEquals("flac", NativeAudioAnalyzer.extensionFor("audio/flac"))
        assertEquals("mp3", NativeAudioAnalyzer.extensionFor("audio/mpeg"))
        assertEquals("m4a", NativeAudioAnalyzer.extensionFor("audio/mp4"))
        assertNull(NativeAudioAnalyzer.extensionFor(null))
    }

    private fun writeWav(file: File, seconds: Int, freq: Double, rate: Int = 44_100) {
        val frames = rate * seconds
        val buffer = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray()).putInt(36 + frames * 2).put("WAVEfmt ".toByteArray())
        buffer.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
        buffer.put("data".toByteArray()).putInt(frames * 2)
        repeat(frames) { i -> buffer.putShort((sin(2 * PI * freq * i / rate) * 0.5 * Short.MAX_VALUE).toInt().toShort()) }
        file.writeBytes(buffer.array())
    }
}
