package dev.angel.sonora.engine.recommender.ia

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Corre en un teléfono o emulador (`gradlew :engine:recommender:connectedDebugAndroidTest`): la llave del teléfono del
 * portero (ADR 0039) en el Keystore de verdad. Usa la llave de la app de prueba, no la de Surco.
 */
@RunWith(AndroidJUnit4::class)
class IaDeviceKeyTest {
    private val key = AndroidKeystoreDeviceKey()

    @After
    fun clean() = key.reset()

    @Test
    fun theKeyHasAnAttestationChain() {
        val chain = key.chain()
        assertTrue("la cadena tiene ${chain.size} certificados", chain.size >= MIN_CHAIN)
        val leaf = CertificateFactory.getInstance("X.509").generateCertificate(chain.first().inputStream()) as X509Certificate
        assertNotNull("la hoja no trae la constancia de llave", leaf.getExtensionValue(ATTESTATION_OID))
    }

    @Test
    fun whatIsWrappedForTheLeafOpensWithTheChip() {
        val leaf = CertificateFactory.getInstance("X.509").generateCertificate(key.chain().first().inputStream())
        val aesKey = ByteArray(IaCrypto.AES_KEY_BYTES).also { SecureRandom().nextBytes(it) }
        // Como lo hace el portero: RSA-OAEP con SHA-256 y MGF1-SHA1 hacia la llave pública de la hoja.
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            leaf.publicKey,
            OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT),
        )
        assertArrayEquals(aesKey, key.unwrap(cipher.doFinal(aesKey)))
    }

    private companion object {
        const val MIN_CHAIN = 3
        const val ATTESTATION_OID = "1.3.6.1.4.1.11129.2.1.17"
    }
}
