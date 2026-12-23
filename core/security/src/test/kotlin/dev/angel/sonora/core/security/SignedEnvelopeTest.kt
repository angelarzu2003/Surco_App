package dev.angel.sonora.core.security

import com.google.crypto.tink.subtle.Ed25519Sign
import java.security.MessageDigest
import java.util.Base64
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Solo lo firmado con las llaves de Surco entra a los teléfonos: la política de fuentes y los modelos de IA. */
class SignedEnvelopeTest {
    private val ed25519 = Ed25519Sign.KeyPair.newKeyPair()
    private val mlDsa = mlDsaKey(1)
    private val payload = """{"formato": 1, "archivos": {"mapa.bin": {"sha256": "ab12", "bytes": 4}}}""".toByteArray()

    private val single = SignedEnvelope(base64(ed25519.publicKey), "")
    private val double = SignedEnvelope(base64(ed25519.publicKey), sha256(mlDsa.publicKey))

    private fun mlDsaKey(seed: Byte) = MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_87, ByteArray(32) { seed })

    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun sha256(bytes: ByteArray): String = base64(MessageDigest.getInstance("SHA-256").digest(bytes))

    private fun signature(key: MLDSAPrivateKeyParameters, bytes: ByteArray): ByteArray = MLDSASigner().run {
        init(true, key)
        update(bytes, 0, bytes.size)
        generateSignature()
    }

    private fun envelope(
        content: ByteArray = payload,
        classic: ByteArray = Ed25519Sign(ed25519.privateKey).sign(payload),
        quantumKey: ByteArray? = mlDsa.publicKey,
        quantum: ByteArray? = signature(mlDsa, payload),
    ): String = listOfNotNull(
        "payload" to content,
        "signature" to classic,
        quantumKey?.let { "mldsaKey" to it },
        quantum?.let { "mldsaSignature" to it },
    ).joinToString(",", "{", "}") { (name, bytes) -> "\"$name\":\"${base64(bytes)}\"" }

    @Test
    fun `with both signatures the content comes out as it was signed`() {
        assertArrayEquals(payload, double.open(envelope()))
    }

    @Test
    fun `before there is an ML-DSA key the Ed25519 signature is enough and the extra fields do not get in the way`() {
        assertArrayEquals(payload, single.open(envelope(quantumKey = null, quantum = null)))
        assertArrayEquals(payload, single.open(envelope()))
    }

    @Test
    fun `breaking only one of the two signatures is not enough`() {
        val stranger = Ed25519Sign.KeyPair.newKeyPair()
        assertNull("falta la ML-DSA", double.open(envelope(quantumKey = null, quantum = null)))
        assertNull(double.open(envelope(quantum = null)))
        assertNull("Ed25519 de otro", double.open(envelope(classic = Ed25519Sign(stranger.privateKey).sign(payload))))
        val other = mlDsaKey(2)
        val allOther = envelope(quantumKey = other.publicKey, quantum = signature(other, payload))
        assertNull("otra llave ML-DSA dentro del sobre", double.open(allOther))
        assertNull("firma ML-DSA de otro", double.open(envelope(quantum = signature(other, payload))))
        assertNull("firma cortada", double.open(envelope(quantum = signature(mlDsa, payload).copyOf(100))))
    }

    @Test
    fun `a changed content is rejected`() {
        val changed = payload.copyOf().also { it[0] = 'x'.code.toByte() }
        assertNull(double.open(envelope(content = changed)))
        assertNull(single.open(envelope(content = changed)))
        // Como si alguien pudiera falsificar la Ed25519: la ML-DSA sigue siendo de otro contenido.
        assertNull(double.open(envelope(content = changed, classic = Ed25519Sign(ed25519.privateKey).sign(changed))))
    }

    @Test
    fun `garbage is rejected without failing`() {
        listOf("", "no es json", "[]", "{}", """{"payload":"%%%","signature":"%%%"}""", """{"payload":{},"signature":[]}""").forEach {
            assertNull(it, single.open(it))
            assertNull(it, double.open(it))
        }
    }

    @Test
    fun `the reason of a rejection is told once and only when there is one`() {
        val reasons = mutableListOf<Exception>()
        double.open(envelope(), reasons::add)
        assertEquals(emptyList<Exception>(), reasons)
        double.open(envelope(quantumKey = null, quantum = null), reasons::add)
        double.open(envelope(quantum = signature(mlDsaKey(2), payload)), reasons::add)
        assertEquals(2, reasons.size)
    }

    @Test
    fun `an envelope made by the tool opens`() {
        // Hecho con tools/politica-fuentes y llaves de prueba (no son las de Surco).
        val fromTool = requireNotNull(javaClass.getResource("/sobre-de-prueba.json")).readText()
        assertNotNull(SignedEnvelope(TOOL_ED25519, TOOL_ML_DSA).open(fromTool))
    }

    private companion object {
        const val TOOL_ED25519 = "RXWZpcCkk/+/2ErFGV1J4EY2reaXwSHfrveCd5jFAbE="
        const val TOOL_ML_DSA = "+LQZpih69mWgkDMqCWUiYmzBrlpf/suxHu/ogFnHeGM="
    }
}
