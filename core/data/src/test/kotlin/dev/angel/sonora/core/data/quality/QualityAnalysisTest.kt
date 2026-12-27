package dev.angel.sonora.core.data.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QualityAnalysisTest : QualityDatabaseTest() {

    @Test
    fun `the worst sounding songs go first and the lossless ones are left alone`() = runTest {
        seed(entity("2", title = "Sin pérdida"), mp3("3", 128, "Baja"), mp3("4", 192, "Estándar"))
        val progress = mutableListOf<Triple<Int, Int, String>>()

        assertTrue(analysis.run { progress += Triple(it.done, it.total, it.current.title) })

        assertEquals(listOf("Baja" to QualityLevel.LOW, "Estándar" to QualityLevel.STANDARD), finder.asked)
        assertEquals(listOf(Triple(0, 2, "Baja"), Triple(1, 2, "Estándar")), progress)
        assertNull(analysis.current.value)
    }

    @Test
    fun `the high quality ones do not wait for the others, nor stop when YouTube does not answer`() = runTest {
        val lower = (1..5).map { mp3("$it", 128, "Baja $it") }
        val high = (6..9).map { mp3("$it", 320, "Alta $it") }
        seed(*(lower + high).toTypedArray())
        lower.forEach { finder.answers[it.title] = null }

        assertFalse("faltan las de YouTube", analysis.run())

        val asked = finder.asked.map { it.first }
        assertEquals(high.map { it.title }, asked.filter { it.startsWith("Alta") })
        assertEquals("tres sin respuesta y descansa", 3, asked.count { it.startsWith("Baja") })
    }

    @Test
    fun `a cut in the network does not use up the tries of a song`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"))
        finder.answers["A"] = null
        finder.onAsk = { network.canStream.value = false }

        assertFalse(analysis.run())
        assertNull("como si no se hubiera buscado", dao.songs().first { it.track.title == "A" }.check)
        assertEquals(listOf("A"), finder.asked.map { it.first })
    }

    @Test
    fun `a network that comes back in a moment does not stop it`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"))
        finder.onAsk = { title ->
            if (title == "A") {
                network.canStream.value = false
                backgroundScope.launch(Dispatchers.IO) {
                    delay(50)
                    network.canStream.value = true
                }
            }
        }

        assertTrue(analysis.run())
        assertEquals(listOf("A", "B"), finder.asked.map { it.first })
    }

    @Test
    fun `the songs that come while it searches are searched too`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"))
        finder.onAsk = { title -> if (title == "B") runBlocking { downloaded("C", kbps = 60) } }
        val totals = mutableListOf<Int>()

        assertTrue(analysis.run { totals += it.total })

        assertEquals(listOf("A", "B", "C"), finder.asked.map { it.first })
        assertEquals("la cuenta también las incluye", listOf(2, 2, 3), totals)
        assertTrue(dao.songs().all { it.toSong().reviewed })
    }

    @Test
    fun `a song that gets a better file while it searches is looked up again by its new quality`() = runTest {
        val song = downloaded("A", kbps = 60)
        finder.onAsk = { if (finder.asked.size == 1) runBlocking { finishDownload(song.id, kbps = 160) } }

        assertTrue(analysis.run())

        assertEquals(listOf("A" to QualityLevel.LOW, "A" to QualityLevel.HIGH), finder.asked)
    }

    private suspend fun downloaded(title: String, kbps: Int): Track {
        val song = remotes.upsert(listOf(RemoteTrack(TrackSource.YOUTUBE, "id-$title", title, "Artista", durationMs = 200_000))).single()
        finishDownload(song.id, kbps)
        return song
    }

    @Test
    fun `each turn counts from the start of the one before`() = runTest {
        val pace = Pace(6.seconds, testTimeSource)
        val starts = listOf(2.seconds, 9.seconds, 1.seconds).map { answer ->
            pace.next()
            currentTime.also { delay(answer) }
        }

        assertEquals(listOf(0L, 6_000L, 15_000L), starts)
    }

    @Test
    fun `what was found is kept and is not asked again`() = runTest {
        seed(mp3("1", 128, "Con mejor"), mp3("2", 128, "Sin mejor"))
        finder.answers["Con mejor"] = listOf(opus("Con mejor"))
        analysis.run()

        assertEquals(1, analysis.improvable())
        assertEquals(listOf("Con mejor"), dao.songs().map { it.toSong() }.filter { it.options.isNotEmpty() }.map { it.track.title })

        finder.asked.clear()
        assertTrue(analysis.run())
        assertEquals(emptyList<Any>(), finder.asked)
    }

    @Test
    fun `a file without a written bitrate is judged by its size`() = runTest {
        // 10 MB en 200 segundos son 400 kbps: Alta.
        seed(mp3("1", null, "Pesada"), mp3("2", null, "Ligera").copy(sizeBytes = 2_500_000))

        analysis.run()

        assertEquals(setOf("Ligera" to QualityLevel.LOW, "Pesada" to QualityLevel.HIGH), finder.asked.toSet())
    }

    @Test
    fun `a song without an answer waits for the others and is left after three tries`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"), mp3("3", 192, "C"))
        finder.answers["A"] = null

        assertTrue(analysis.run())

        assertEquals(listOf("A", "B", "C", "A", "A"), finder.asked.map { it.first })
        assertTrue(dao.songs().all { it.toSong().reviewed })
    }

    @Test
    fun `half an answer can already be chosen and is asked again later`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"))
        finder.answers["A"] = listOf(opus("A", kbps = 70))
        finder.halfway += "A"

        val offered = mutableListOf<Int?>()
        analysis.run {
            offered += kbpsOffered("A")
            if (it.current.title == "B") {
                finder.halfway.clear()
                finder.answers["A"] = listOf(opus("A", kbps = 160))
            }
        }

        assertEquals(listOf("A", "B", "A"), finder.asked.map { it.first })
        assertEquals("mientras se vuelve a preguntar, ya está para elegir", listOf(null, 70, 70), offered)
        assertEquals(160, kbpsOffered("A"))
    }

    @Test
    fun `what was found first is kept when the next try finds nothing`() = runTest {
        seed(mp3("1", 128, "A"))
        finder.answers["A"] = listOf(opus("A", kbps = 70))
        finder.halfway += "A"

        analysis.run { if (finder.asked.isNotEmpty()) finder.answers["A"] = null }

        assertEquals(3, finder.asked.size)
        assertEquals(70, kbpsOffered("A"))

        // Contestan todas y ya no está: entonces sí se quita.
        dao.retryHalfway()
        finder.answers.clear()
        finder.halfway.clear()
        analysis.run()
        assertNull(kbpsOffered("A"))
    }

    @Test
    fun `a version chosen while it is still being searched is not lost`() = runTest {
        val song = seed(mp3("1", 128, "A"), mp3("2", 128, "B")).first()
        finder.answers["A"] = listOf(opus("A", kbps = 70))
        finder.halfway += "A"

        analysis.run { if (it.current.title == "B") dao.request(song.id.value, NEW_TRACK) }

        val row = dao.songs().first { it.track.id == song.id.value }
        assertEquals(NEW_TRACK, row.check?.newTrackId)
        assertTrue("ya se eligió: no se busca más", row.toSong().reviewed)
    }

    @Test
    fun `when the pages stop answering it stops, and later it goes on where it was`() = runTest {
        seed(mp3("1", 128, "A"), mp3("2", 128, "B"), mp3("3", 128, "C"), mp3("4", 128, "D"), mp3("5", 128, "E"))
        listOf("B", "C", "D").forEach { finder.answers[it] = null }

        assertFalse(analysis.run())
        assertEquals(listOf("A", "B", "C", "D"), finder.asked.map { it.first })

        finder.asked.clear()
        finder.answers.clear()
        assertTrue(analysis.run())
        assertEquals("primero la que falta por preguntar", listOf("E", "B", "C", "D"), finder.asked.map { it.first })
    }

    @Test
    fun `songs that already failed are not used up while the pages are down`() = runTest {
        val songs = (1..12).map { mp3("$it", 128, "S%02d".format(it)) }
        seed(*songs.toTypedArray())
        songs.forEach { finder.answers[it.title] = null }

        repeat(4) { assertFalse(analysis.run()) }
        assertEquals("tres en cada vuelta", 12, finder.asked.size)

        finder.asked.clear()
        assertFalse(analysis.run())
        assertEquals(8, finder.asked.size)
        assertTrue(dao.songs().none { it.toSong().reviewed })
    }

    @Test
    fun `without a connection nothing is asked`() = runTest {
        seed(mp3("1", 128, "A"))
        network.canStream.value = false

        assertFalse(analysis.run())
        assertEquals(emptyList<Any>(), finder.asked)
    }

    @Test
    fun `a song whose file changed is searched again`() = runTest {
        seed(mp3("1", 128, "A"))
        analysis.run()
        finder.asked.clear()

        seed(mp3("1", 192, "A"))
        analysis.run()

        assertEquals(listOf("A" to QualityLevel.STANDARD), finder.asked)
    }

    private suspend fun kbpsOffered(title: String): Int? =
        dao.songs().map { it.toSong() }.first { it.track.title == title }.options.firstOrNull()?.candidate?.bitrateKbps

    private companion object {
        const val NEW_TRACK = 99L
    }
}
