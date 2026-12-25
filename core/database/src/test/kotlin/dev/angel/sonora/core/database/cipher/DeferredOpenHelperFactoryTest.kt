package dev.angel.sonora.core.database.cipher

import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteFullException
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.database.SonoraDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DeferredOpenHelperFactoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the real helper (and the key) is created only when the database is first used`() = runTest {
        var created = 0
        val db = Room.inMemoryDatabaseBuilder(context, SonoraDatabase::class.java)
            .openHelperFactory(
                DeferredOpenHelperFactory {
                    created++
                    FrameworkSQLiteOpenHelperFactory()
                },
            )
            .build()

        // Construir la base no debe pedir la clave (eso ocurre en el hilo principal al inyectar).
        assertEquals(0, created)

        assertEquals(0, db.trackDao().observeCount().first())
        assertEquals(1, created)

        db.trackDao().observeCount().first()
        assertEquals(1, created)
        db.close()
    }

    /** Abre bien solo después de [failures] intentos con [error]. */
    private class Failing(private val real: SupportSQLiteOpenHelper, private val error: () -> SQLException?) :
        SupportSQLiteOpenHelper by real {
        override val writableDatabase: SupportSQLiteDatabase get() = error()?.let { throw it } ?: real.writableDatabase
        override val readableDatabase: SupportSQLiteDatabase get() = error()?.let { throw it } ?: real.readableDatabase
    }

    private var setAside = 0

    private fun helper(allowed: Boolean = true, error: () -> SQLException?): SupportSQLiteOpenHelper {
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) = Unit
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val configuration = SupportSQLiteOpenHelper.Configuration.builder(context).name(null).callback(callback).build()
        val factory = DeferredOpenHelperFactory(
            setAside = {
                setAside++
                allowed
            },
        ) {
            SupportSQLiteOpenHelper.Factory { Failing(FrameworkSQLiteOpenHelperFactory().create(it), error) }
        }
        return factory.create(configuration)
    }

    @Test
    fun `a damaged database is set aside and the app starts with an empty one`() {
        val opened = helper { if (setAside == 0) SQLiteDatabaseCorruptException("malformed") else null }
        assertTrue(opened.writableDatabase.isOpen)
        assertEquals(1, setAside)
        assertTrue("y sigue siendo la misma", opened.readableDatabase.isOpen)
        assertEquals(1, setAside)
        opened.close()
    }

    @Test
    fun `failing just once does not set anything aside`() {
        var failures = 0
        val opened = helper { if (failures++ == 0) SQLiteDatabaseCorruptException("malformed") else null }
        assertTrue(opened.writableDatabase.isOpen)
        assertEquals(0, setAside)
        opened.close()
    }

    @Test
    fun `other errors do not mean damage and are thrown as they are`() {
        val full = helper { SQLiteFullException("sin espacio") }
        assertThrows(SQLiteFullException::class.java) { full.writableDatabase }
        assertEquals(0, setAside)

        val unsure = helper(allowed = false) { SQLiteDatabaseCorruptException("malformed") }
        assertThrows(SQLiteDatabaseCorruptException::class.java) { unsure.writableDatabase }
        assertEquals("no se supo la clave: no se toca nada", 1, setAside)
    }

    @Test
    fun `damage found later is that query's problem, the whole database is not set aside`() {
        var damaged = false
        val opened = helper { if (damaged) SQLiteDatabaseCorruptException("malformed") else null }
        assertTrue(opened.writableDatabase.isOpen)
        damaged = true
        assertThrows(SQLiteDatabaseCorruptException::class.java) { opened.writableDatabase }
        assertEquals(0, setAside)
        opened.close()
    }
}
