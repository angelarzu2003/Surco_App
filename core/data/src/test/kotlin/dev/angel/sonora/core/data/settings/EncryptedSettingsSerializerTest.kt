package dev.angel.sonora.core.data.settings

import androidx.datastore.core.CorruptionException
import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import dev.angel.sonora.core.security.KeystoreUnavailableException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.GeneralSecurityException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class EncryptedSettingsSerializerTest {

    private fun newAead(): Aead {
        AeadConfig.register()
        return KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
            .build()
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private suspend fun stored(aead: Aead): ByteArray = ByteArrayOutputStream().also { output ->
        EncryptedSettingsSerializer { aead }.writeTo(StoredSettings(musicFolders = setOf("content://carpeta")), output)
    }.toByteArray()

    @Test
    fun `a Keystore that does not answer is not treated as damaged settings`() = runTest {
        val bytes = stored(newAead())
        val serializer = EncryptedSettingsSerializer { throw GeneralSecurityException("Keystore no disponible") }

        try {
            serializer.readFrom(ByteArrayInputStream(bytes))
            fail("debía avisar que el Keystore no respondió")
        } catch (e: KeystoreUnavailableException) {
            // DataStore solo reemplaza el archivo con CorruptionException; una IOException lo deja como está.
            assertTrue(e.cause is GeneralSecurityException)
        }
    }

    @Test
    fun `settings encrypted with another key are reported as damaged`() = runTest {
        val bytes = stored(newAead())
        val other = newAead()

        try {
            EncryptedSettingsSerializer { other }.readFrom(ByteArrayInputStream(bytes))
            fail("debía reportarse como dañado")
        } catch (_: CorruptionException) {
            // Es lo único que hace volver a los valores por defecto.
        }
    }

    @Test
    fun `settings are read back with the same key`() = runTest {
        val aead = newAead()
        val read = EncryptedSettingsSerializer { aead }.readFrom(ByteArrayInputStream(stored(aead)))
        assertEquals(setOf("content://carpeta"), read.musicFolders)
    }
}
