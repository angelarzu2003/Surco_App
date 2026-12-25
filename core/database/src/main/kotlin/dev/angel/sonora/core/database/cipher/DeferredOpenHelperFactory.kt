package dev.angel.sonora.core.database.cipher

import android.database.SQLException
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException

/** El archivo no es (o ya no es) una base que se pueda abrir. Sin espacio, ocupada o sin permiso son otros errores. */
internal fun SQLException.isDamage(): Boolean = this is SQLiteDatabaseCorruptException || this is SQLiteNotADatabaseException

/**
 * Room crea el "open helper" al construir la base (en el hilo principal), pero la base se abre
 * después, en un hilo de fondo. Este envoltorio retrasa la creación del helper real hasta ese
 * momento, así obtener la clave (Keystore + descifrado) nunca bloquea la interfaz.
 *
 * SQLCipher no hace nada con una base dañada (la de Android la borra): cada consulta fallaba para siempre y la app quedaba
 * inservible. Si no abre ni al segundo intento, [setAside] la aparta y se empieza con una vacía; con `false` no se toca nada
 * y el error sigue su camino.
 */
class DeferredOpenHelperFactory(
    private val setAside: (SQLException) -> Boolean = { false },
    private val createFactory: () -> SupportSQLiteOpenHelper.Factory,
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        DeferredOpenHelper(configuration, setAside) { createFactory().create(configuration) }
}

private class DeferredOpenHelper(
    private val configuration: SupportSQLiteOpenHelper.Configuration,
    private val setAside: (SQLException) -> Boolean,
    private val create: () -> SupportSQLiteOpenHelper,
) : SupportSQLiteOpenHelper {

    private var writeAheadLogging: Boolean? = null
    private var current: SupportSQLiteOpenHelper? = null

    /** Ya se abrió bien una vez en este proceso: desde ahí un error es de esa consulta, no del archivo entero. */
    @Volatile private var opened = false

    override val databaseName: String?
        get() = configuration.name

    override val writableDatabase: SupportSQLiteDatabase
        get() = open { it.writableDatabase }

    override val readableDatabase: SupportSQLiteDatabase
        get() = open { it.readableDatabase }

    @Synchronized
    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
        writeAheadLogging = enabled
        current?.setWriteAheadLoggingEnabled(enabled)
    }

    @Synchronized
    override fun close() {
        current?.close()
    }

    @Synchronized
    private fun delegate(): SupportSQLiteOpenHelper = current ?: create().also { helper ->
        writeAheadLogging?.let(helper::setWriteAheadLoggingEnabled)
        current = helper
    }

    private fun open(get: (SupportSQLiteOpenHelper) -> SupportSQLiteDatabase): SupportSQLiteDatabase =
        if (opened) get(delegate()) else firstOpen(get)

    @Synchronized
    private fun firstOpen(get: (SupportSQLiteOpenHelper) -> SupportSQLiteDatabase): SupportSQLiteDatabase {
        val damage = damageOf(get) ?: return get(delegate())
        forget()
        val again = damageOf(get)
        if (again != null) {
            forget()
            if (!setAside(again)) throw damage
        }
        return get(delegate()).also { opened = true }
    }

    /** null si abrió; el error si el archivo está dañado. Cualquier otro error sale tal cual. */
    private fun damageOf(get: (SupportSQLiteOpenHelper) -> SupportSQLiteDatabase): SQLException? = try {
        get(delegate())
        opened = true
        null
    } catch (e: SQLException) {
        if (!e.isDamage()) throw e
        e
    }

    private fun forget() {
        current?.close()
        current = null
    }
}
