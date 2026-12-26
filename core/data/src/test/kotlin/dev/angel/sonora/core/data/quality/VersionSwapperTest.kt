package dev.angel.sonora.core.data.quality

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.database.entity.LyricsEntity
import dev.angel.sonora.core.database.entity.LyricsOffsetEntity
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.QualityLevel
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VersionSwapperTest : QualityDatabaseTest() {

    @Test
    fun `the new version takes the place of the old one in likes, lists and history`() = swapping {
        val old = seed(mp3("1", 128, "Mi nombre")).single()
        library.setLiked(old.id, true)
        val list = playlist("Favoritas", old)
        history.record(PlayEvent(old.id, 1_000, 200_000, 200_000, PlayEndReason.COMPLETED, PlayOrigin.MANUAL, AudioOutput.SPEAKER))
        val new = improve(old, opus("Nombre en YouTube"))

        assertEquals("no cambia hasta que el archivo está completo", listOf(old.id), liked())
        finishDownload(new)
        moved(old)

        assertEquals(listOf(new), liked())
        assertEquals(listOf(new), entries(list))
        val now = library.observeTracks(TrackFilter.All).first().single { it.id == new }
        assertEquals("conserva su nombre y su álbum", listOf("Mi nombre", "Artista", "Álbum"), listOf(now.title, now.artist, now.album))
        assertEquals("la de antes sigue en el teléfono", listOf(old.id), leftovers())
        assertEquals(listOf(new), library.observeMostPlayed(5).first().map { it.id })
    }

    @Test
    fun `the lyrics go along, with the timing the user gave them`() = swapping {
        val old = seed(mp3("1", 128, "Una")).single()
        val lyrics = LyricsEntity(old.id.value, "[00:01.00]Hola", null, instrumental = false, found = true, source = "x", fetchedAt = 1)
        db.streamingDao().upsertLyrics(lyrics)
        db.streamingDao().upsertLyricsOffset(LyricsOffsetEntity(old.id.value, 500))
        val new = improve(old, opus("Una"))

        finishDownload(new)
        moved(old)

        assertEquals(lyrics.copy(trackId = new.value), db.streamingDao().getLyrics(new.value))
        assertEquals(500L, db.streamingDao().observeLyricsOffset(new.value).first())
    }

    @Test
    fun `a list that already had the new version does not repeat it`() = swapping {
        val old = seed(mp3("1", 128, "Una")).single()
        val new = remotes.upsert(listOf(checkNotNull(opus("Una").remote))).single()
        val both = playlist("Las dos", old, new)
        improve(old, opus("Una"))

        finishDownload(new.id)
        moved(old)

        assertEquals(listOf(new.id), entries(both))
    }

    @Test
    fun `a linked list does not bring the old version back`() = swapping {
        val old = seed(mp3("1", 128, "Una")).single()
        val list = playlist("De un enlace", old)
        playlists.setSource(list, "https://lista.example/1")
        val new = improve(old, opus("Una"))

        finishDownload(new)
        moved(old)

        assertEquals(listOf(old.uri), db.playlistDao().removedUris(list.value))
    }

    @Test
    fun `a file that did not come out better changes nothing`() = swapping {
        val old = seed(mp3("1", 192, "Una")).single()
        library.setLiked(old.id, true)
        val new = improve(old, opus("Una"))

        finishDownload(new, kbps = 70)
        dao.observeSongs().first { rows -> rows.single { it.track.id == old.id.value }.check?.newTrackId == null }

        assertEquals(listOf(old.id), liked())
        assertEquals(emptyList<TrackId>(), leftovers())
    }

    @Test
    fun `a download that changes to a better format keeps its place`() = swapping {
        val option = opus("Una", kbps = 160)
        val song = remotes.upsert(listOf(checkNotNull(option.remote))).single()
        finishDownload(song.id, kbps = 50)
        val new = improve(song, option)
        assertEquals("es la misma canción", song.id, new)
        assertEquals(QualityLevel.LOW, check(song).level.let(QualityLevel::valueOf))

        downloads.markDone(song.id, checkNotNull(downloads.file(song.id)).copy(bitrateKbps = 150))
        val after = dao.observeSongs().first { rows -> rows.single().check?.level == QualityLevel.HIGH.name }

        assertEquals(null, after.single().check?.newTrackId)
        assertEquals(emptyList<TrackId>(), leftovers())
    }

    @Test
    fun `a version that was already downloaded is not downloaded again`() = swapping {
        val old = seed(mp3("1", 128, "Una")).single()
        val option = opus("Una")
        val ready = remotes.upsert(listOf(checkNotNull(option.remote))).single()
        finishDownload(ready.id)

        improve(old, option)
        moved(old)

        assertEquals(emptyList<Any>(), downloader.enqueued)
        assertEquals(listOf(old.id), leftovers())
    }

    @Test
    fun `only what is better than the new one is still offered`() = swapping {
        val old = seed(mp3("1", 128, "Una")).single()
        val new = improve(old, opus("Una"), found = listOf(flac("Una"), opus("Una")))

        finishDownload(new)
        moved(old)

        val song = dao.songs().single { it.track.id == new.value }.toSong()
        assertTrue("ya no hace falta buscarla", song.reviewed)
        assertEquals(listOf(QualityLevel.LOSSLESS), song.options.map { it.candidate.quality })
    }

    /** Con [VersionSwapper.watch] atendiendo mientras dura la prueba. */
    private fun swapping(test: suspend CoroutineScope.() -> Unit) = runTest {
        watching()
        test()
    }

    private fun TestScope.watching() = backgroundScope.launch { swapper.watch() }

    /** Analiza, elige [option] y devuelve la canción que se va a bajar. */
    private suspend fun improve(song: Track, option: QualityOption, found: List<QualityOption> = listOf(option)): TrackId {
        finder.answers[song.title] = found
        analysis.run()
        swapper.request(mapOf(song.id to option))
        return TrackId(checkNotNull(check(song).newTrackId))
    }

    private suspend fun check(song: Track) = checkNotNull(dao.song(song.id.value)?.check)

    private suspend fun moved(song: Track) =
        dao.observeSongs().first { rows -> rows.any { it.track.id == song.id.value && it.check?.moved == true } }

    private suspend fun liked() = library.observeTracks(TrackFilter.Liked).first().map { it.id }

    private suspend fun playlist(name: String, vararg songs: Track): PlaylistId =
        playlists.create(name, "").also { list -> playlists.addTracks(list, songs.map { it.id }, allowDuplicates = false) }

    private suspend fun entries(list: PlaylistId) = playlists.getEntries(list).map { it.track.id }

    private suspend fun leftovers() = dao.songs().map { it.toSong() }.leftovers().map { it.track.id }
}
