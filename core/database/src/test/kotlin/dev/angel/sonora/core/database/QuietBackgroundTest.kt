package dev.angel.sonora.core.database

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.database.cipher.DeferredOpenHelperFactory
import dev.angel.sonora.core.database.di.DatabaseModule.withQuietBackground
import dev.angel.sonora.core.domain.diagnostics.Faults
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Con el teléfono lleno la base no abre: las pantallas reciben el error y la app no se cierra. */
@RunWith(AndroidJUnit4::class)
class QuietBackgroundTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val noted = CopyOnWriteArrayList<Throwable>()
    private val closedTheApp = CopyOnWriteArrayList<Throwable>()
    private val before = Thread.getDefaultUncaughtExceptionHandler()
    private var full = true

    private val db = Room.inMemoryDatabaseBuilder(context, SonoraDatabase::class.java)
        .openHelperFactory(
            DeferredOpenHelperFactory {
                if (full) throw SQLiteFullException("database or disk is full")
                FrameworkSQLiteOpenHelperFactory()
            },
        )
        .withQuietBackground()
        .build()

    @Before
    fun listen() {
        Faults.sink = Faults.Sink { _, error, _ -> error?.let(noted::add) }
        Thread.setDefaultUncaughtExceptionHandler { _, error -> closedTheApp += error }
    }

    @After
    fun stop() {
        Faults.sink = null
        Thread.setDefaultUncaughtExceptionHandler(before)
        db.close()
    }

    private suspend fun songs() = db.trackDao().pageRows(SimpleSQLiteQuery("SELECT t.*, 0 AS liked, 0 AS downloaded FROM tracks t"))
        .load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))

    @Test
    fun `the library page gets the error, watching for changes is only noted and it opens once there is space`() = runBlocking {
        assertTrue(songs() is PagingSource.LoadResult.Error)
        withTimeout(WAIT_MS) { while (noted.isEmpty()) delay(10) }
        assertEquals(emptyList<Throwable>(), closedTheApp)

        full = false
        assertTrue(songs() is PagingSource.LoadResult.Page)
        assertEquals(0, db.trackDao().observeCount().first())
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
