package dev.angel.sonora.core.database.cipher

import android.database.SQLException
import java.io.File
import net.zetetic.database.sqlcipher.SQLiteDatabase

/**
 * Clave "cruda" de SQLCipher (`x'<64 hex>'`): se usa tal cual, sin PBKDF2. La derivación (256 000 iteraciones)
 * existe para endurecer contraseñas que escribe una persona; la nuestra ya son 256 bits aleatorios protegidos por el
 * Keystore, así que solo costaba tiempo, y se pagaba al abrir cada conexión del grupo de lectura (varios segundos al
 * arrancar en un teléfono lento).
 */
internal object RawKey {
    fun of(secret: ByteArray): ByteArray =
        "x'${secret.joinToString("") { "%02x".format(it.toInt() and BYTE_MASK) }}'".toByteArray(Charsets.US_ASCII)

    private const val BYTE_MASK = 0xFF
}

/**
 * Pasa una base existente (cifrada con la derivación de la contraseña) a la clave cruda con `PRAGMA rekey`, una sola
 * vez; [marker] recuerda que ya se hizo. Si algo falla se sigue usando la clave anterior y se reintenta al próximo
 * arranque: nunca se pierde la base.
 */
internal class RawKeyMigration(private val database: File, private val marker: File) {

    /** Clave con la que abrir la base. [freshSecret]: el secreto es nuevo y no hay base que migrar. */
    fun keyFor(secret: ByteArray, freshSecret: Boolean): ByteArray {
        val raw = RawKey.of(secret)
        return when {
            marker.exists() && !freshSecret -> raw

            freshSecret || !database.exists() -> raw.also { markDone() }

            else -> try {
                SQLiteDatabase.openDatabase(database.path, secret, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { db ->
                    // rekey es transaccional en SQLCipher: o queda todo con la clave nueva o nada cambia.
                    db.rawExecSQL("PRAGMA rekey = \"${raw.toString(Charsets.US_ASCII)}\"")
                }
                markDone()
                raw
            } catch (_: SQLException) {
                secret
            }
        }
    }

    private fun markDone() {
        marker.parentFile?.mkdirs()
        marker.writeText(VERSION)
    }

    private companion object {
        const val VERSION = "1"
    }
}
