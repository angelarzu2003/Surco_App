package dev.angel.sonora.di

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

class HiddenSecretsTest {
    private val cert = "20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8"

    /** Lo mismo que hace `sonoraHiddenSecret` de build-logic al compilar. */
    private fun hide(plain: String, withCert: String) =
        "h1:" + Base64.getEncoder().encodeToString(HiddenSecrets.xor(plain.toByteArray(Charsets.UTF_8), withCert))

    @Test
    fun `the key comes back only with the original signature`() {
        val key = "abcDEF123-una_clave-larga-de-mas-de-32-caracteres"
        val hidden = hide(key, cert)
        assertEquals(key, HiddenSecrets.reveal(hidden, cert))
        // La huella como la muestra keytool (con dos puntos y en mayúsculas) es la misma.
        assertEquals(key, HiddenSecrets.reveal(hidden, cert.uppercase().chunked(2).joinToString(":")))
        // Otra firma (copia modificada): vacía.
        assertEquals("", HiddenSecrets.reveal(hidden, "d991b457" + cert.drop(8)))
    }

    @Test
    fun `test builds keep the key as it is and a damaged value gives nothing`() {
        assertEquals("tal-cual", HiddenSecrets.reveal("tal-cual", cert))
        assertEquals("", HiddenSecrets.reveal("", cert))
        assertEquals("", HiddenSecrets.reveal("h1:%%%no-es-base64", cert))
    }
}
