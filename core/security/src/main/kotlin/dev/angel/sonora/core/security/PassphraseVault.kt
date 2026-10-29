package dev.angel.sonora.core.security

import com.google.crypto.tink.Aead
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * Guarda una contraseña aleatoria (la de la base de datos) cifrada con [aead] en [file].
 * Sin Android: se prueba en la JVM con una clave de Tink en memoria.
 */
class PassphraseVault(private val file: File, private val aead: () -> Aead, private val random: SecureRandom = SecureRandom()) {

    sealed interface Result {
        val passphrase: ByteArray

        /** Ya existía y se pudo leer. */
        class Existing(override val passphrase: ByteArray) : Result

        /**
         * Es nueva: no había clave, o la anterior ya no se puede descifrar (p. ej. se borró el Keystore).
         * Los datos cifrados con la anterior son irrecuperables y deben descartarse.
         */
        class Created(override val passphrase: ByteArray) : Result
    }

    fun getOrCreate(): Result {
        if (file.exists()) {
            try {
                return Result.Existing(aead().decrypt(file.readBytes(), ASSOCIATED_DATA))
            } catch (_: GeneralSecurityException) {
                file.delete()
            }
        }
        val passphrase = ByteArray(PASSPHRASE_BYTES).also(random::nextBytes)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(aead().encrypt(passphrase, ASSOCIATED_DATA))
        // Escritura atómica: nunca queda un archivo de clave a medias.
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        return Result.Created(passphrase)
    }

    private companion object {
        const val PASSPHRASE_BYTES = 32
        val ASSOCIATED_DATA = "sonora-db-passphrase-v1".encodeToByteArray()
    }
}
