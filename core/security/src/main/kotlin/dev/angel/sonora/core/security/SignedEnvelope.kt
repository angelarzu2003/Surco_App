package dev.angel.sonora.core.security

import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import org.bouncycastle.crypto.signers.MLDSASigner

/**
 * El sobre firmado con el que el dueño manda algo a los teléfonos: la política de fuentes y los manifiestos de los modelos
 * de IA (`tools/politica-fuentes`, ADR 0044). Lleva `payload` y `signature` (Ed25519), en base64, y desde la doble firma
 * también `mldsaKey` y `mldsaSignature` (ML-DSA-87, que una computadora cuántica no puede falsificar). Las versiones
 * anteriores a la doble firma ignoran esos dos campos, así que el mismo archivo sirve para todas.
 *
 * Con [mlDsaKeySha256] se exigen las DOS firmas: romper solo una no alcanza. La llave ML-DSA pesa 2,6 KB, por eso viaja en
 * el sobre y la app solo lleva su SHA-256: una llave que no sea exactamente esa se rechaza. Vacío = todavía no hay llave
 * ML-DSA y vale solo la Ed25519.
 */
class SignedEnvelope(ed25519Key: String, mlDsaKeySha256: String) {
    private val ed25519 = Base64.getDecoder().decode(ed25519Key)
    private val pinnedMlDsa = Base64.getDecoder().decode(mlDsaKeySha256)

    /** Lo que hay dentro si las firmas son de Surco; null si falta alguna, no son auténticas o no se entiende. */
    fun open(envelope: String): ByteArray? = try {
        val fields = Json.parseToJsonElement(envelope).jsonObject
        val payload = fields.bytes("payload")
        Ed25519Verify(ed25519).verify(fields.bytes("signature"), payload)
        payload.takeIf { pinnedMlDsa.isEmpty() || hasMlDsa(fields, it) }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        // También el JSON o el base64 mal formados.
        null
    } catch (_: NoSuchElementException) {
        null
    }

    private fun hasMlDsa(fields: JsonObject, payload: ByteArray): Boolean {
        val key = fields.bytes("mldsaKey")
        if (!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(key), pinnedMlDsa)) return false
        val verifier = MLDSASigner()
        verifier.init(false, MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_87, key))
        verifier.update(payload, 0, payload.size)
        return verifier.verifySignature(fields.bytes("mldsaSignature"))
    }

    private fun JsonObject.bytes(name: String): ByteArray = Base64.getDecoder().decode(getValue(name).jsonPrimitive.content)
}
