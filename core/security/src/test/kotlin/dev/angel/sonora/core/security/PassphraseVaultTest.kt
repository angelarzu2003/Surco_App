package dev.angel.sonora.core.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import java.security.GeneralSecurityException
import java.security.ProviderException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PassphraseVaultTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun newAead(): Aead {
        AeadConfig.register()
        return KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
            .build()
            .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
    }

    private fun openWithoutWaiting(open: () -> Aead): Aead = openWithKeystore(sleep = {}, open = open)

    @Test
    fun `first call creates a 32 byte passphrase and later calls return the same one`() {
        val aead = newAead()
        val file = tmp.root.resolve("keys/db.key")
        val vault = PassphraseVault(file, { aead })

        val created = vault.getOrCreate()
        assertTrue(created is PassphraseVault.Result.Created)
        assertEquals(32, created.passphrase.size)

        val again = PassphraseVault(file, { aead }).getOrCreate()
        assertTrue(again is PassphraseVault.Result.Existing)
        assertArrayEquals(created.passphrase, again.passphrase)
    }

    @Test
    fun `the passphrase is never written in plain text`() {
        val aead = newAead()
        val file = tmp.root.resolve("db.key")
        val passphrase = PassphraseVault(file, { aead }).getOrCreate().passphrase
        val stored = file.readBytes()
        assertFalse(stored.toList().windowed(passphrase.size).any { it == passphrase.toList() })
    }

    @Test
    fun `a lost master key yields a new passphrase instead of crashing`() {
        val file = tmp.root.resolve("db.key")
        val original = PassphraseVault(file, { newAead() }).getOrCreate().passphrase

        // Otra clave (como si el Keystore se hubiera borrado): no puede descifrar la anterior.
        val recovered = PassphraseVault(file, { newAead() }).getOrCreate()
        assertTrue(recovered is PassphraseVault.Result.Created)
        assertFalse(original.contentEquals(recovered.passphrase))
        assertTrue("la clave ilegible se aparta, no se borra", tmp.root.resolve("db.key.lost").exists())
    }

    @Test
    fun `a transient Keystore failure keeps the same passphrase`() {
        val aead = newAead()
        val file = tmp.root.resolve("db.key")
        val original = PassphraseVault(file, { aead }).getOrCreate().passphrase

        var calls = 0
        val flaky = {
            if (calls++ == 0) throw GeneralSecurityException("Keystore no disponible")
            aead
        }
        val result = PassphraseVault(file, flaky, openAead = ::openWithoutWaiting).getOrCreate()

        assertTrue(result is PassphraseVault.Result.Existing)
        assertArrayEquals(original, result.passphrase)
    }

    @Test
    fun `a Keystore that keeps failing touches nothing and the key survives until it returns`() {
        val aead = newAead()
        val file = tmp.root.resolve("db.key")
        val original = PassphraseVault(file, { aead }).getOrCreate().passphrase
        val stored = file.readBytes()

        listOf(GeneralSecurityException("caído"), ProviderException("caído")).forEach { failure ->
            val broken = PassphraseVault(file, { throw failure }, openAead = ::openWithoutWaiting)
            assertThrows(KeystoreUnavailableException::class.java) { broken.getOrCreate() }
            assertArrayEquals(stored, file.readBytes())
        }

        val back = PassphraseVault(file, { aead }).getOrCreate()
        assertTrue(back is PassphraseVault.Result.Existing)
        assertArrayEquals(original, back.passphrase)
    }

    @Test
    fun `without a working Keystore no first passphrase is invented`() {
        val file = tmp.root.resolve("db.key")
        val broken = PassphraseVault(file, { throw GeneralSecurityException("caído") }, openAead = ::openWithoutWaiting)

        assertThrows(KeystoreUnavailableException::class.java) { broken.getOrCreate() }
        assertFalse(file.exists())
    }
}
