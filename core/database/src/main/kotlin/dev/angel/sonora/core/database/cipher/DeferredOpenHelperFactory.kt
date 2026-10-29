package dev.angel.sonora.core.database.cipher

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper

/**
 * Room crea el "open helper" al construir la base (en el hilo principal), pero la base se abre
 * después, en un hilo de fondo. Este envoltorio retrasa la creación del helper real hasta ese
 * momento, así obtener la clave (Keystore + descifrado) nunca bloquea la interfaz.
 */
class DeferredOpenHelperFactory(private val createFactory: () -> SupportSQLiteOpenHelper.Factory) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        DeferredOpenHelper(configuration) { createFactory().create(configuration) }
}

private class DeferredOpenHelper(private val configuration: SupportSQLiteOpenHelper.Configuration, create: () -> SupportSQLiteOpenHelper) :
    SupportSQLiteOpenHelper {

    private var writeAheadLogging: Boolean? = null
    private val lazyDelegate = lazy {
        create().also { helper -> writeAheadLogging?.let(helper::setWriteAheadLoggingEnabled) }
    }
    private val delegate by lazyDelegate

    override val databaseName: String?
        get() = configuration.name

    @Synchronized
    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
        if (lazyDelegate.isInitialized()) delegate.setWriteAheadLoggingEnabled(enabled) else writeAheadLogging = enabled
    }

    override val writableDatabase: SupportSQLiteDatabase
        get() = delegate.writableDatabase

    override val readableDatabase: SupportSQLiteDatabase
        get() = delegate.readableDatabase

    override fun close() {
        if (lazyDelegate.isInitialized()) delegate.close()
    }
}
