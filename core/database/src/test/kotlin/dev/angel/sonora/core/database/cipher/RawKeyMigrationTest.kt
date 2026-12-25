package dev.angel.sonora.core.database.cipher

import android.database.SQLException
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RawKeyMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val secret = ByteArray(32) { it.toByte() }
    private val raw = RawKey.of(secret)
    private val database by lazy { tmp.root.resolve("base.db") }
    private val marker by lazy { tmp.root.resolve("base.rawkey") }

    /** Con qué clave está cifrada la base ahora mismo. */
    private var current = secret
    private var opened = 0

    private fun migration() = RawKeyMigration(database, marker) { key, newKey ->
        opened++
        if (!key.contentEquals(current)) throw SQLException("file is not a database")
        if (newKey != null) current = newKey
    }

    @Before
    fun oldDatabase() {
        database.writeText("datos")
    }

    @Test
    fun `an old database moves to the raw key once`() {
        assertArrayEquals(raw, migration().keyFor(secret, freshSecret = false))
        assertArrayEquals("la base cambió de clave", raw, current)
        assertArrayEquals(raw, migration().keyFor(secret, freshSecret = false))
        assertEquals("ya marcada, no se vuelve a abrir aparte", 1, opened)
    }

    @Test
    fun `closing the app right after the change does not lose the data`() {
        migration().keyFor(secret, freshSecret = false)
        // Se cerró antes de escribir la marca (o no había espacio para escribirla).
        marker.delete()
        assertArrayEquals(raw, migration().keyFor(secret, freshSecret = false))
        assertTrue(marker.exists())
    }

    @Test
    fun `if nothing opens it the old key stays and it is tried again next time`() {
        current = "otra".toByteArray()
        assertArrayEquals(secret, migration().keyFor(secret, freshSecret = false))
        assertFalse(marker.exists())
    }

    @Test
    fun `a new database uses the raw key from the start`() {
        database.delete()
        assertArrayEquals(raw, migration().keyFor(secret, freshSecret = false))
        assertArrayEquals(raw, migration().keyFor(secret, freshSecret = true))
        assertEquals(0, opened)
    }
}
