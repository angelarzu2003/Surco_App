package dev.angel.sonora.engine.youtube

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.SongFinder
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Una lista compartida desde otro Surco: unas canciones traen su enlace y otras (las del teléfono) hay que buscarlas. */
class SharedListReaderTest {

    /** Contesta con la canción pedida, salvo las de [failing] (YouTube no contesta) y las de [missing] (no existe). */
    private class FakeFinder(private val failing: Set<String> = emptySet(), private val missing: Set<String> = emptySet()) : SongFinder {
        val asked = mutableListOf<String>()

        override suspend fun find(title: String, artist: String, durationMs: Long): RemoteTrack? {
            asked += title
            if (title in failing) throw IOException("sin respuesta")
            if (title in missing) return null
            return RemoteTrack(TrackSource.YOUTUBE, "id-$title", title, artist, durationMs = durationMs)
        }

        override suspend fun describe(youtubeId: String): RemoteTrack? = null
    }

    private fun list(vararg songs: String) = "«Viaje» · ${songs.size} canciones\n" + songs.withIndex().joinToString("") { (i, title) ->
        val link = if (title.startsWith("Con enlace")) "watch?v=abcdefghi%02d".format(i) else "search?q=x"
        "\n${i + 1}. $title — Artista\nhttps://music.youtube.com/$link"
    }

    @Test
    fun `a search that fails only leaves that song out`() = runTest {
        val finder = FakeFinder(failing = setOf("Dos"), missing = setOf("Tres"))
        val progress = mutableListOf<Int>()

        val read = SharedListReader(finder).read(list("Uno", "Dos", "Tres", "Cuatro")) { done, _ -> progress += done }

        assertEquals("Viaje", read.name)
        assertEquals(listOf("Uno", "Cuatro"), read.found.map { it.title })
        assertEquals(4, read.total)
        assertEquals(listOf(1, 2, 3, 4), progress)
    }

    @Test
    fun `when YouTube stops answering it stops searching, and the songs with their link still come in`() = runTest {
        val mute = List(20) { "Muda $it" }
        val finder = FakeFinder(failing = mute.toSet())

        val read = SharedListReader(finder).read(list(*mute.toTypedArray(), "Con enlace")) { _, _ -> }

        assertEquals(listOf("Con enlace"), read.found.map { it.title })
        assertEquals("no insiste con las demás", 12, finder.asked.size)
    }

    @Test
    fun `a song that does not exist is not the same as YouTube not answering`() = runTest {
        val gone = SharedListReader(FakeFinder(missing = setOf("Uno", "Dos"))).read(list("Uno", "Dos")) { _, _ -> }
        assertEquals(emptyList<RemoteTrack>() to false, gone.found to gone.unanswered)

        val mute = SharedListReader(FakeFinder(failing = setOf("Dos"))).read(list("Uno", "Dos")) { _, _ -> }
        assertEquals(listOf("Uno") to true, mute.found.map { it.title } to mute.unanswered)
    }
}
