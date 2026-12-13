package dev.angel.sonora.engine.recommender.ia

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.ProviderException
import java.security.SecureRandom

/** La llave del teléfono con la que el portero cifra la llave de cada modelo (ADR 0039). Detrás de una interfaz para probar. */
internal interface IaDeviceKey {
    /** La constancia de llave: la cadena de certificados en DER, de la hoja a la raíz. La crea si no existe. */
    fun chain(): List<ByteArray>

    /** Descifra con la privada lo que mandó el portero. Lanza `InvalidKeyException` si la llave ya no sirve. */
    fun unwrap(wrapped: ByteArray): ByteArray

    /** Borra la llave (se invalidó): la próxima vez se crea otra. */
    fun reset()
}

/**
 * RSA 2048 en el `AndroidKeyStore` (alias [ALIAS]), solo para descifrar con OAEP y SHA-256, sin autenticación de usuario
 * (tiene que servir en segundo plano). Primero en StrongBox; si no hay, en el TEE. Con el reto al crearla, Android
 * firma una constancia que dice qué app la creó, con qué firma y si el teléfono tiene el arranque bloqueado.
 */
internal class AndroidKeystoreDeviceKey : IaDeviceKey {

    private val keyStore by lazy { KeyStore.getInstance(KEYSTORE).apply { load(null) } }

    override fun chain(): List<ByteArray> {
        ensure()
        val chain = keyStore.getCertificateChain(ALIAS)
        check(!chain.isNullOrEmpty()) { "el Keystore no dio la constancia de la llave" }
        return chain.map { it.encoded }
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        ensure()
        val key = keyStore.getKey(ALIAS, null) as? PrivateKey ?: error("no se encontró la llave del teléfono")
        return IaCrypto.unwrapKey(key, wrapped)
    }

    override fun reset() {
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
    }

    private fun ensure() {
        if (keyStore.containsAlias(ALIAS)) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return generate(strongBox = false)
        try {
            generate(strongBox = true)
        } catch (_: ProviderException) {
            // StrongBoxUnavailableException (no hay o está ocupado): en el TEE. La clase base, como en core/security.
            generate(strongBox = false)
        }
    }

    private fun generate(strongBox: Boolean) {
        val challenge = ByteArray(CHALLENGE_BYTES).also { SecureRandom().nextBytes(it) }
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(KEY_BITS)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setAttestationChallenge(challenge)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) builder.setIsStrongBoxBacked(true)
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE).apply { initialize(builder.build()) }.generateKeyPair()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "surco_ia_portero"
        const val KEY_BITS = 2048
        const val CHALLENGE_BYTES = 32
    }
}
