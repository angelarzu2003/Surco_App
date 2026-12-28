package dev.angel.sonora.engine.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.playback.auto.AutoBrowseTree
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lo que pide el auto o el asistente: por voz, tocando en una carpeta o sin decir qué. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class RequestedItemsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val player = ExoPlayer.Builder(context).build()
    private val songs = listOf(testTrack(1, title = "Luz de neón"), testTrack(2, title = "Marea alta"), testTrack(3, title = "Ruta 66"))
    private val library = FakeLibraryRepository().apply { tracks.value = songs }
    private val recommender = FakeRecommender()
    private val tree = AutoBrowseTree(
        context,
        library,
        FakePlaylistRepository(),
        recommender,
        FakeDownloadStore(),
        FakeOnlineCatalog(),
    )
    private val lastSession = LastSession(context, library)
    private val requested = RequestedItems(tree, library, lastSession)

    @After
    fun release() = player.release()

    private fun spoken(query: String?) = MediaItem.Builder()
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery(query).build())
        .build()

    private suspend fun ask(item: MediaItem) = requested.fromOutside(player, listOf(item), startIndex = -1, startPositionMs = 0)

    private suspend fun fails(item: MediaItem): Boolean = try {
        ask(item)
        false
    } catch (e: UnsupportedOperationException) {
        e.message == "Nada que poner"
    }

    private fun tracks(items: List<MediaItem>) = items.map { MediaIds.trackId(it.mediaId)?.value }

    @Test
    fun `a spoken search plays what it finds, and with nothing found the queue stays`() = runTest {
        assertEquals(listOf(2L), tracks(ask(spoken("marea")).mediaItems))
        assertTrue("sin resultados falla, y Media3 no toca la cola", fails(spoken("algo que no existe")))
    }

    @Test
    fun `asking for music without saying which goes on with the queue`() = runTest {
        player.setMediaItems(songs.map { it.toMediaItem() }, 1, 30_000)
        for (query in listOf(null, "", " ")) {
            val queue = ask(spoken(query))
            assertEquals(listOf(1L, 2L, 3L), tracks(queue.mediaItems))
            assertEquals(1, queue.startIndex)
            assertEquals(30_000L, queue.startPositionMs)
        }
    }

    @Test
    fun `without a queue, the last one`() = runTest {
        player.setMediaItems(songs.map { it.toMediaItem() }, 2, 5_000)
        lastSession.save(player)
        player.clearMediaItems()

        val queue = ask(spoken(""))

        assertEquals(listOf(1L, 2L, 3L), tracks(queue.mediaItems))
        assertEquals(2, queue.startIndex)
        assertEquals(5_000L, queue.startPositionMs)
    }

    @Test
    fun `without any queue, what you like, and with an empty library nothing`() = runTest {
        assertEquals("sin recomendaciones, tus canciones", setOf(1L, 2L, 3L), tracks(ask(spoken("")).mediaItems).toSet())

        val mix = Mix("for-you", MixKind.FOR_YOU, "", listOf(Recommendation(songs[2], RecommendationReason.Session, 1f)))
        recommender.home.value = HomeRecommendations(forYou = mix)
        val queue = ask(spoken("")).mediaItems
        assertEquals(listOf(3L), tracks(queue))
        assertEquals(PlayOrigin.RECOMMENDATION, MediaIds.origin(queue.single().mediaId))

        recommender.home.value = HomeRecommendations()
        library.tracks.value = emptyList()
        assertTrue(fails(spoken("")))
    }

    @Test
    fun `an audio address from outside is not played`() = runTest {
        val address = MediaItem.Builder()
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(songs[0].toMediaItem().requestMetadata.mediaUri).build())
            .build()
        assertTrue(fails(address))
        assertEquals("la de la propia app sí", 1, requested.resolve(listOf(address)).size)
    }

    @Test
    fun `a song tapped in a folder brings the folder and drops the name of the list from before`() = runTest {
        player.playlistMetadata = androidx.media3.common.MediaMetadata.Builder().setTitle("Gimnasio").build()

        val queue = ask(tree.children(MediaIds.SONGS)[1])

        assertEquals(listOf(1L, 2L, 3L), tracks(queue.mediaItems))
        assertEquals(1, queue.startIndex)
        assertNull(player.playlistMetadata.title)
    }
}
