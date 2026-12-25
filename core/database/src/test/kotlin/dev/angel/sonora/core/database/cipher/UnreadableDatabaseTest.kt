package dev.angel.sonora.core.database.cipher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UnreadableDatabaseTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val lost by lazy { LostLibrary(tmp.root.resolve("claves/perdida")) }

    @Test
    fun `the database and its journal are set aside, not deleted`() {
        val database = tmp.root.resolve("sonora.db").apply { writeText("base") }
        tmp.root.resolve("sonora.db-wal").writeText("diario")
        assertFalse(lost.isLost)

        UnreadableDatabase.setAside(database, lost)

        assertTrue("se ofrece recuperar la copia", lost.isLost)
        lost.forget()
        assertFalse(lost.isLost)

        assertFalse(database.exists())
        assertFalse(tmp.root.resolve("sonora.db-wal").exists())
        assertEquals("base", tmp.root.resolve("sonora.db.lost").readText())
        assertEquals("diario", tmp.root.resolve("sonora.db-wal.lost").readText())
    }

    @Test
    fun `a first install has nothing to set aside and keeps the previous copy`() {
        val previous = tmp.root.resolve("sonora.db.lost").apply { writeText("anterior") }

        UnreadableDatabase.setAside(tmp.root.resolve("sonora.db"), lost)

        assertFalse("sin base anterior no se perdió nada", lost.isLost)
        assertEquals("anterior", previous.readText())
    }

    @Test
    fun `only the latest unreadable database is kept`() {
        tmp.root.resolve("sonora.db.lost").writeText("anterior")
        tmp.root.resolve("sonora.db-wal.lost").writeText("diario anterior")
        val database = tmp.root.resolve("sonora.db").apply { writeText("nueva") }

        UnreadableDatabase.setAside(database, lost)

        assertEquals("nueva", tmp.root.resolve("sonora.db.lost").readText())
        assertFalse("un diario viejo no debe quedar junto a otra base", tmp.root.resolve("sonora.db-wal.lost").exists())
    }
}
