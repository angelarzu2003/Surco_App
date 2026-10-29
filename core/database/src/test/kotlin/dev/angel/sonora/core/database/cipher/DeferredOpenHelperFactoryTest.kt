package dev.angel.sonora.core.database.cipher

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.database.SonoraDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}
