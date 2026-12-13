package dev.angel.sonora.engine.recommender.ia

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

/**
 * Descifrar las torres de un modelo (ADR 0039), igual que las cifra la PC (`F:\IA\portero\cifrar_modelo.mjs`):
 *
 * `SURCOENC` | `0x01` | nonce (12) | AES-256-GCM(datos) | etiqueta (16), con AAD `"<versión>/<archivo>"`.
 *
 * La llave AES llega del portero cifrada para la llave del teléfono con RSA-OAEP (SHA-256, MGF1-SHA1: lo que soportan
 * todos los Keystore). Nada de lo descifrado se escribe a disco: la torre queda en un búfer directo para LiteRT.
 */
internal object IaCrypto {
    private val MAGIC = "SURCOENC".toByteArray(Charsets.US_ASCII)
    private const val FORMAT: Byte = 1
    private const val NONCE_AT = 9
    private const val NONCE_BYTES = 12
    private const val HEADER_BYTES = NONCE_AT + NONCE_BYTES
    private const val TAG_BYTES = 16
    private const val TAG_BITS = TAG_BYTES * 8
    const val AES_KEY_BYTES = 32

    /** El AAD de un archivo: no se puede cambiar una torre por otra ni pasarla a otra versión. */
    fun aad(version: String, file: String): String = "$version/$file"

    /** Empieza como un modelo cifrado de Surco. */
    fun isEncrypted(data: ByteArray): Boolean =
        data.size > HEADER_BYTES + TAG_BYTES && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC) && data[MAGIC.size] == FORMAT

    /**
     * La torre descifrada en un búfer directo (orden nativo), lista para `Interpreter(ByteBuffer)`. Lanza
     * `AEADBadTagException` si la llave, la versión o el archivo no coinciden, o si cambió un solo byte.
     */
    fun decrypt(data: ByteArray, key: ByteArray, aad: String): ByteBuffer {
        require(isEncrypted(data)) { "no es un modelo cifrado de Surco" }
        require(key.size == AES_KEY_BYTES) { "la llave del modelo no tiene $AES_KEY_BYTES bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, data, NONCE_AT, NONCE_BYTES))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val out = ByteBuffer.allocateDirect(data.size - HEADER_BYTES - TAG_BYTES).order(ByteOrder.nativeOrder())
        // Datos y etiqueta juntos, como espera Java.
        cipher.doFinal(ByteBuffer.wrap(data, HEADER_BYTES, data.size - HEADER_BYTES), out)
        out.rewind()
        return out
    }

    /** La llave AES del modelo, a partir de lo que respondió el portero ([wrapped], ya sin base64). */
    fun unwrapKey(privateKey: PrivateKey, wrapped: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        cipher.init(Cipher.DECRYPT_MODE, privateKey, OAEP)
        val key = cipher.doFinal(wrapped)
        if (key.size != AES_KEY_BYTES) {
            key.fill(0)
            throw IllegalArgumentException("la llave del modelo no tiene $AES_KEY_BYTES bytes")
        }
        return key
    }

    private val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)
}
