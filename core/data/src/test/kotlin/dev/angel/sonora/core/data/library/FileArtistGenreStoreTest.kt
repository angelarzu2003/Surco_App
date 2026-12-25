package dev.angel.sonora.core.data.library

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileArtistGenreStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `genres survive closing the app`() = runTest {
        val file = tmp.root.resolve("generos.json")
        FileArtistGenreStore(file) { 0 }.remember("Joji", "R&B")
        assertEquals(listOf("R&B"), FileArtistGenreStore(file) { 0 }.all().values.toList())
    }

    @Test
    fun `without room to write they are kept while the app is open`() = runTest {
        // Donde va la carpeta hay un archivo: escribir falla igual que con el teléfono lleno.
        val blocked = tmp.newFile("lleno").resolve("generos.json")
        val store = FileArtistGenreStore(blocked) { 0 }
        store.remember("Joji", "R&B")
        store.remember("Nadie", null)
        assertEquals(listOf("R&B"), store.all().values.toList())
        assertTrue(store.asked("Nadie"))
    }
}
