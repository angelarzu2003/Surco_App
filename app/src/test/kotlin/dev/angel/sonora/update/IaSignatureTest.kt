package dev.angel.sonora.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.crypto.tink.subtle.Ed25519Sign
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Solo un manifiesto firmado con la llave de Surco decide qué archivos de un modelo se usan. */
@RunWith(AndroidJUnit4::class)
class IaSignatureTest {
    private val keys = Ed25519Sign.KeyPair.newKeyPair()
    private val manifest = """{"formato": 1, "archivos": {"mapa.bin": {"sha256": "ab12", "bytes": 4}}}""".toByteArray()

    private fun envelope(payload: ByteArray, signedPayload: ByteArray = payload, keyPair: Ed25519Sign.KeyPair = keys): ByteArray {
        val signature = Ed25519Sign(keyPair.privateKey).sign(signedPayload)
        val encoder = Base64.getEncoder()
        return """{"payload":"${encoder.encodeToString(payload)}","signature":"${encoder.encodeToString(signature)}"}""".toByteArray()
    }

    @Test
    fun `a manifest signed with the key comes out as it was signed`() {
        assertArrayEquals(manifest, IaSignature.manifest(envelope(manifest), keys.publicKey))
    }

    @Test
    fun `a changed manifest, another key or garbage are rejected`() {
        val changed = """{"formato": 1, "archivos": {"mapa.bin": {"sha256": "ffff", "bytes": 4}}}""".toByteArray()
        assertNull(IaSignature.manifest(envelope(changed, signedPayload = manifest), keys.publicKey))
        assertNull(IaSignature.manifest(envelope(manifest, keyPair = Ed25519Sign.KeyPair.newKeyPair()), keys.publicKey))
        assertNull(IaSignature.manifest("no es json".toByteArray(), keys.publicKey))
        assertNull(IaSignature.manifest("""{"payload":"%%%","signature":"%%%"}""".toByteArray(), keys.publicKey))
    }
}
