package dev.angel.sonora.core.database.cipher

import android.database.SQLException
import java.io.File
import java.io.IOException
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
internal class RawKeyMigration(
    private val database: File,
    private val marker: File,
    /** Abre la base con una clave y, si se da otra, la cambia por esa. Las pruebas lo reemplazan: SQLCipher es nativo. */
    private val open: (key: ByteArray, newKey: ByteArray?) -> Unit = { key, newKey -> openCipher(database, key, newKey) },
) {

    /**
     * false: no se supo con cuál clave abre por algo que no es un daño (sin espacio, ocupada). Entonces que no abra no dice
     * que la base esté mal y no se aparta.
     */
    var isSure = true
        private set

    /** Clave con la que abrir la base. [freshSecret]: el secreto es nuevo y no hay base que migrar. */
    fun keyFor(secret: ByteArray, freshSecret: Boolean): ByteArray {
        val raw = RawKey.of(secret)
        return when {
            marker.exists() && !freshSecret -> raw

            freshSecret || !database.exists() -> raw.also { markDone() }

            // Si la app se cerró justo entre el cambio de clave y la marca, la base ya abre con la cruda: sin mirar eso
            // se probaba para siempre con la anterior y los datos no volvían a aparecer.
            opens(secret, newKey = raw) || opens(raw) -> raw.also { markDone() }

            else -> secret
        }
    }

    private fun opens(key: ByteArray, newKey: ByteArray? = null): Boolean = try {
        open(key, newKey)
        true
    } catch (e: SQLException) {
        if (!e.isDamage()) isSure = false
        false
    }

    /** Sin espacio no se puede anotar: en el próximo arranque se vuelve a probar con cuál abre. */
    private fun markDone() {
        try {
            marker.parentFile?.mkdirs()
            marker.writeText(VERSION)
        } catch (_: IOException) {
            marker.delete()
        }
    }

    private companion object {
        const val VERSION = "1"

        fun openCipher(database: File, key: ByteArray, newKey: ByteArray?) {
            SQLiteDatabase.openDatabase(database.path, key, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { db ->
                // rekey es transaccional en SQLCipher: o queda todo con la clave nueva o nada cambia.
                if (newKey != null) db.rawExecSQL("PRAGMA rekey = \"${newKey.toString(Charsets.US_ASCII)}\"")
            }
        }
    }
}
