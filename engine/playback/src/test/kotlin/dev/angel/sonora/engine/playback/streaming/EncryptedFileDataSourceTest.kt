package dev.angel.sonora.engine.playback.streaming

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import dev.angel.sonora.core.security.DownloadCipher
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.GeneralSecurityException
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Descargas cifradas: se leen completas o desde cualquier punto, y no se pueden cambiar de nombre. */
@RunWith(AndroidJUnit4::class)
class EncryptedFileDataSourceTest {

    @get:Rule
    val folder = TemporaryFolder()

    // Segmentos de 4 KB: con unos cientos de KB ya hay saltos entre segmentos.
    private val cipher = DownloadCipher {
        StreamingAeadConfig.register()
        KeysetHandle.generateNew(KeyTemplates.get("AES128_GCM_HKDF_4KB"))
            .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
    }
    private val audio = Random(7).nextBytes(300_000)

    private fun encryptedFile(name: String = "yt_abc.m4a.senc"): File = File(folder.root, name).also { file ->
        cipher.encrypting(file.outputStream(), DownloadCipher.baseNameOf(file)).use { it.write(audio) }
    }

    private fun readAll(position: Long, length: Long = C.LENGTH_UNSET.toLong(), file: File = encryptedFile()): ByteArray {
        val source = RoutingDataSource(FileDataSource(), EncryptedFileDataSource(cipher))
        val spec = DataSpec.Builder().setUri(Uri.fromFile(file)).setPosition(position).setLength(length).build()
        val out = ByteArrayOutputStream()
        try {
            val announced = source.open(spec)
            val buffer = ByteArray(10_000)
            while (true) {
                val read = source.read(buffer, 0, buffer.size)
                if (read == C.RESULT_END_OF_INPUT) break
                out.write(buffer, 0, read)
            }
            assertEquals(announced, out.size().toLong())
        } finally {
            source.close()
        }
        return out.toByteArray()
    }

    @Test
    fun `the whole file decrypts to the original audio and is not stored in clear`() {
        val file = encryptedFile()
        assertFalse(file.readBytes().copyOfRange(0, 1_000).contentEquals(audio.copyOfRange(0, 1_000)))
        assertArrayEquals(audio, readAll(0, file = file))
    }

    @Test
    fun `seeking reads from the middle of a segment, also with a fixed length`() {
        assertArrayEquals(audio.copyOfRange(123_457, audio.size), readAll(123_457))
        assertArrayEquals(audio.copyOfRange(4_090, 4_090 + 20_000), readAll(4_090, 20_000))
    }

    @Test
    fun `plain files still go through the normal file source`() {
        val plain = File(folder.root, "yt_abc.m4a").apply { writeBytes(audio) }
        assertArrayEquals(audio, readAll(0, file = plain))
    }

    @Test
    fun `a file renamed to another song does not decrypt`() {
        val moved = File(folder.root, "yt_other.m4a.senc")
        encryptedFile().renameTo(moved)
        assertThrows(Exception::class.java) { readAll(0, file = moved) }.let { error ->
            assertEquals(
                true,
                generateSequence(error as Throwable) { it.cause }.any {
                    it is GeneralSecurityException ||
                        it is java.io.IOException
                },
            )
        }
    }
}
