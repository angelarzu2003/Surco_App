package dev.angel.sonora.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.aead.PredefinedAeadParameters
import java.security.InvalidKeyException
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Un Keystore de mentira que falla como el de verdad: con otra clave el descifrado da AEADBadTagException. */
@RunWith(AndroidJUnit4::class)
class KeysetsTest {

    private val prefs: SharedPreferences =
        ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("llaves", Context.MODE_PRIVATE)
    private var key: SecretKey? = null

    /** El Keystore no contesta (servicio ocupado, recién encendido el teléfono). */
    private var silent = false
    private var created = 0

    private val master = object : Keysets.MasterKey {
        override fun create() {
            if (exists()) return
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            created++
        }

        override fun exists(): Boolean = if (silent) throw UnrecoverableKeyException("ocupado") else key != null
    }

    private fun keysets() = Keysets(prefs, master, ::read, sleep = {})

    /** Lo mismo que hace Tink: abre el que hay guardado o crea uno. */
    private fun read(name: String): KeysetHandle {
        if (silent) throw UnrecoverableKeyException("ocupado")
        val current = key ?: throw InvalidKeyException("Keystore cannot load the key")
        val stored = prefs.getString(name, null)
        if (stored != null) {
            val plain = cipher(Cipher.DECRYPT_MODE, current).doFinal(Base64.getDecoder().decode(stored))
            return TinkProtoKeysetFormat.parseKeyset(plain, InsecureSecretKeyAccess.get())
        }
        val handle = KeysetHandle.newBuilder()
            .addEntry(KeysetHandle.generateEntryFromParameters(PredefinedAeadParameters.AES256_GCM).withRandomId().makePrimary())
            .build()
        val plain = TinkProtoKeysetFormat.serializeKeyset(handle, InsecureSecretKeyAccess.get())
        val sealed = Base64.getEncoder().encodeToString(cipher(Cipher.ENCRYPT_MODE, current).doFinal(plain))
        prefs.edit().putString(name, sealed).commit()
        return handle
    }

    private fun cipher(mode: Int, key: SecretKey) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(128, ByteArray(12))) }

    @Before
    fun setUp() {
        AeadConfig.register()
        prefs.edit().clear().commit()
    }

    @Test
    fun `the first time creates the key and later the same keys open`() {
        val first = keysets().open("ajustes")
        assertTrue(first.equalsKeyset(keysets().open("ajustes")))
        assertEquals(1, created)
    }

    @Test
    fun `a Keystore that does not answer never replaces the key`() {
        val first = keysets().open("ajustes")
        silent = true
        assertThrows(UnrecoverableKeyException::class.java) { keysets().open("ajustes") }
        assertThrows(UnrecoverableKeyException::class.java) { keysets().open("descargas") }
        silent = false
        assertTrue("al volver, lo de siempre se abre", first.equalsKeyset(keysets().open("ajustes")))
        assertEquals(1, created)
    }

    @Test
    fun `a key that only disappears for a moment is not replaced either`() {
        val first = keysets().open("ajustes")
        val real = key
        key = null
        // Antes, "no está" bastaba para crear otra encima: lo guardado quedaba ilegible para siempre.
        assertThrows(KeyStoreException::class.java) { keysets().open("descargas") }
        var waits = 0
        val back = Keysets(prefs, master, ::read) {
            waits++
            key = real
        }.open("ajustes")
        assertEquals(1, waits)
        assertTrue(first.equalsKeyset(back))
        assertEquals(1, created)
    }

    @Test
    fun `a key that is really gone starts over and keeps the old one aside`() {
        val first = keysets().open("ajustes")
        keysets().open("descargas")
        val old = prefs.getString("ajustes", null)
        key = null

        val fresh = keysets().open("ajustes")

        assertFalse(first.equalsKeyset(fresh))
        assertEquals(old, prefs.getString("ajustes.lost", null))
        assertTrue("todos dependían de la misma clave", prefs.contains("descargas.lost") && !prefs.contains("descargas"))
        assertTrue("y desde ahí todo sigue normal", fresh.equalsKeyset(keysets().open("ajustes")))
        keysets().open("descargas")
        assertEquals(2, created)
    }

    @Test
    fun `phones where an older version already replaced the key recover too`() {
        val first = keysets().open("ajustes")
        key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val fresh = keysets().open("ajustes")
        assertFalse(first.equalsKeyset(fresh))
        assertTrue(fresh.equalsKeyset(keysets().open("ajustes")))
    }
}
