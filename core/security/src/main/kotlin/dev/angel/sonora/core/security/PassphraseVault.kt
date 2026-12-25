package dev.angel.sonora.core.security

import com.google.crypto.tink.Aead
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * Guarda una contraseña aleatoria (la de la base de datos) cifrada con [aead] en [file].
 * Sin Android: se prueba en la JVM con una clave de Tink en memoria.
 */
class PassphraseVault(
    private val file: File,
    private val aead: () -> Aead,
    private val random: SecureRandom = SecureRandom(),
    private val openAead: (() -> Aead) -> Aead = { open -> openWithKeystore(open = open) },
) {

    sealed interface Result {
        val passphrase: ByteArray

        /** Ya existía y se pudo leer. */
        class Existing(override val passphrase: ByteArray) : Result

        /**
         * Es nueva: no había clave, o el juego de claves abrió bien y aun así no descifra la anterior (se perdió la clave
         * maestra y [Keysets] empezó de nuevo). Los datos cifrados con la anterior no se pueden leer con esta.
         */
        class Created(override val passphrase: ByteArray) : Result
    }

    /** @throws KeystoreUnavailableException si el Keystore no responde: no se toca nada y se puede volver a intentar. */
    fun getOrCreate(): Result {
        // Primero el Keystore: que no responda no dice nada de la clave guardada. Después, el descifrado ya es local.
        val cipher = openAead(aead)
        if (file.exists()) {
            try {
                return Result.Existing(cipher.decrypt(file.readBytes(), ASSOCIATED_DATA))
            } catch (e: GeneralSecurityException) {
                Faults.note(ErrorCode.DATA_KEY_LOST, e)
                file.renameToReplacing(File(file.parentFile, "${file.name}$LOST_SUFFIX"))
            }
        }
        val passphrase = ByteArray(PASSPHRASE_BYTES).also(random::nextBytes)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeBytes(cipher.encrypt(passphrase, ASSOCIATED_DATA))
        // Escritura atómica: nunca queda un archivo de clave a medias.
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
        return Result.Created(passphrase)
    }

    private fun File.renameToReplacing(target: File) {
        target.delete()
        renameTo(target)
    }

    companion object {
        /** Lo que quedó ilegible no se borra: se aparta con este sufijo (solo la última vez). */
        const val LOST_SUFFIX = ".lost"
        private const val PASSPHRASE_BYTES = 32
        private val ASSOCIATED_DATA = "sonora-db-passphrase-v1".encodeToByteArray()
    }
}
