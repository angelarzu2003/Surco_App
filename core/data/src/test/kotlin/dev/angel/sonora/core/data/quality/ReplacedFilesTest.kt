package dev.angel.sonora.core.data.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.library.PhoneDeletion
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.streaming.QualityOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReplacedFilesTest : QualityDatabaseTest() {

    @Test
    fun `the old file leaves the phone once the new one took its place`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()
        library.setLiked(old.id, true)
        val new = improve(old, opus("Una"))
        assertEquals("nada se borra mientras baja", emptyList<String>(), deleted)

        arrives(new)
        gone(old)

        assertEquals(listOf(old.uri), deleted)
        assertEquals("en la cola también", mapOf(old.id to new), queue.replaced.value)
        assertEquals("una sola vez en la biblioteca", listOf(new), songs())
        assertEquals(listOf(new), library.observeTracks(TrackFilter.Liked).first().map { it.id })
    }

    @Test
    fun `an old download is deleted too, and could be downloaded again as any other song`() = replacing {
        val old = remotes.upsert(listOf(checkNotNull(opus("Vieja").remote))).single()
        arrives(old.id, kbps = 50)
        val new = improve(old, opus("Una"))

        arrives(new)
        downloader.removed.first { old.id in it }
        dao.observeSongs().first { rows -> rows.single { it.track.id == old.id.value }.check == null }

        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun `the song that is on is deleted when it is over, and what was heard of it is kept`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()
        queue.current.value = old.id
        val new = improve(old, opus("Una"))
        arrives(new)
        moved(old)
        assertEquals(emptyList<String>(), deleted)

        history.record(PlayEvent(old.id, 1_000, 200_000, 200_000, PlayEndReason.COMPLETED, PlayOrigin.MANUAL, AudioOutput.SPEAKER))
        library.setLiked(old.id, true)
        queue.current.value = null
        gone(old)

        assertEquals(listOf(new), library.observeMostPlayed(5).first().map { it.id })
        assertEquals(listOf(new), library.observeTracks(TrackFilter.Liked).first().map { it.id })
    }

    @Test
    fun `without the new file on the phone the old one stays`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()

        finishDownload(improve(old, opus("Una")))

        assertStays(old)
    }

    @Test
    fun `a new file that does not last the same leaves the old one alone`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()

        arrives(improve(old, opus("Una")), lastsMs = 30_000)

        assertStays(old)
    }

    @Test
    fun `when Android wants to ask, the user deletes it`() = replacing {
        phoneAnswer = PhoneDeletion.ASKS
        val old = seed(mp3("1", 128, "Una")).single()

        arrives(improve(old, opus("Una")))

        assertStays(old, offered = true)
    }

    @Test
    fun `when the old file is not the same any more it stays`() = replacing {
        phoneAnswer = PhoneDeletion.CHANGED
        val old = seed(mp3("1", 128, "Una")).single()

        arrives(improve(old, opus("Una")))

        assertStays(old)
    }

    @Test
    fun `one that stayed is looked at again the next time the app opens`() = runTest {
        watching()
        val old = seed(mp3("1", 128, "Una")).single()
        val new = improve(old, opus("Una"))
        arrives(new, lastsMs = 0)
        assertStays(old)

        lasts(new, 200_000)
        backgroundScope.launch { newReplaced().watch() }
        gone(old)

        assertEquals(listOf(old.uri), deleted)
    }

    @Test
    fun `if the new one goes away while the old one is on, the old one stays`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()
        queue.current.value = old.id
        val new = improve(old, opus("Una"))
        arrives(new)
        moved(old)

        downloads.delete(new)
        queue.current.value = null

        assertStays(old)
    }

    @Test
    fun `what was pending when the app closed is deleted the next time`() = runTest {
        val old = seed(mp3("1", 128, "Una")).single()
        val swapping = backgroundScope.launch { swapper.watch() }
        arrives(improve(old, opus("Una")))
        moved(old)
        swapping.cancel()
        assertEquals(emptyList<String>(), deleted)

        backgroundScope.launch { replaced.watch() }
        gone(old)

        assertEquals(listOf(old.uri), deleted)
    }

    @Test
    fun `a song improved twice while it was on ends up only in its last version`() = replacing {
        val old = seed(mp3("1", 128, "Una")).single()
        queue.current.value = old.id
        val middle = improve(old, opus("Una"))
        arrives(middle)
        moved(old)
        val last = improve(checkNotNull(library.observeTrack(middle).first()), flac("La mejor"))
        arrives(last, mimeType = "audio/flac")
        downloader.removed.first { middle in it }

        queue.current.value = null
        gone(old)

        assertEquals("la cola llega a la última", mapOf(old.id to middle, middle to last), queue.replaced.value)
        assertNull("ya no cuenta como reemplazada", dao.song(middle.value)?.check)
    }

    /** Con [VersionSwapper.watch] y [ReplacedFiles.watch] atendiendo mientras dura la prueba. */
    private fun replacing(test: suspend CoroutineScope.() -> Unit) = runTest {
        watching()
        test()
    }

    private fun TestScope.watching() {
        backgroundScope.launch { swapper.watch() }
        backgroundScope.launch { replaced.watch() }
    }

    /** Analiza, elige [option] y devuelve la canción que se va a bajar. */
    private suspend fun improve(song: Track, option: QualityOption): TrackId {
        finder.answers[song.title] = listOf(option)
        analysis.run()
        swapper.request(mapOf(song.id to option))
        return TrackId(checkNotNull(dao.song(song.id.value)?.check?.newTrackId))
    }

    private suspend fun moved(song: Track) =
        dao.observeSongs().first { rows -> rows.any { it.track.id == song.id.value && it.check?.moved == true } }

    private suspend fun gone(song: Track) = dao.observeSongs().first { rows -> rows.none { it.track.id == song.id.value } }

    /** Sigue en el teléfono. [offered]: la pantalla ofrece borrarla; solo cuando la nueva está bien. */
    private suspend fun assertStays(song: Track, offered: Boolean = false) {
        notes.first { it.isNotEmpty() }
        val check = checkNotNull(dao.song(song.id.value)?.check)
        assertTrue(check.moved)
        assertEquals("se ofrece borrarla", offered, !check.autoDelete)
        assertEquals(emptyList<String>(), deleted)
    }

    private suspend fun songs() = library.observeTracks(TrackFilter.All).first().map { it.id }
}
