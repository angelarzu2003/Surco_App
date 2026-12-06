package dev.angel.sonora.update

import com.google.crypto.tink.subtle.Ed25519Verify
import java.security.GeneralSecurityException
import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

/**
 * La firma del manifiesto de un modelo de IA. Las sumas del manifiesto deciden qué archivos se usan; sin firma, quien
 * pudiera cambiar un Release de `sonora-releases` (una cuenta o un token robados) podía cambiar los modelos y sus sumas a
 * la vez. `manifiesto.firma` es un sobre `{"payload": base64, "signature": base64}` como el de la política de fuentes,
 * con el manifiesto dentro, firmado con la misma llave Ed25519 (`tools/politica-fuentes`, que solo tiene el dueño).
 */
internal object IaSignature {
    const val FILE = "manifiesto.firma"

    /** El manifiesto de dentro del sobre si lo firmó la llave de Surco; null si no (o no se entiende). */
    fun manifest(envelope: ByteArray, publicKey: ByteArray): ByteArray? = try {
        val outer = JSONObject(envelope.decodeToString())
        val payload = Base64.getDecoder().decode(outer.getString("payload"))
        val signature = Base64.getDecoder().decode(outer.getString("signature"))
        Ed25519Verify(publicKey).verify(signature, payload)
        payload
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: JSONException) {
        null
    }
}
