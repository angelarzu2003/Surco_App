package dev.angel.sonora.engine.playback.auto

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeRecommender
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.playback.MediaIds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lo que ve y hace Android Auto: carpetas, tocar dentro de una carpeta y buscar (también por voz). */
@RunWith(AndroidJUnit4::class)
class AutoBrowseTreeTest {

    private val songs = listOf(testTrack(1, title = "Luz de neón"), testTrack(2, title = "Marea alta"), testTrack(3, title = "Ruta 66"))
    private val library = FakeLibraryRepository().apply {
        tracks.value = songs
        recentlyPlayed.value = listOf(songs[2], songs[0])
    }
    private val recommender = FakeRecommender().apply {
        val mix = Mix("for-you", MixKind.FOR_YOU, "", songs.map { Recommendation(it, RecommendationReason.Session, 1f) })
        home.value = HomeRecommendations(forYou = mix, clusterMixes = listOf(mix.copy(id = "c1", kind = MixKind.CLUSTER, label = "Faros")))
    }
    private val catalog = FakeOnlineCatalog().apply {
        results[TrackSource.AUDIUS] =
            listOf(RemoteTrack(TrackSource.AUDIUS, "a1", "Persiana americana", "Soda Stereo", durationMs = 200_000))
    }
    private val tree = AutoBrowseTree(
        ApplicationProvider.getApplicationContext(),
        library,
        FakePlaylistRepository(),
        recommender,
        FakeDownloadStore(),
        catalog,
    )

    @Test
    fun `the root shows recommendations, mixes, recent, likes, downloads, playlists and songs`() = runTest {
        val root = tree.children(MediaIds.ROOT)
        assertEquals(7, root.size)
        assertTrue(root.all { it.mediaMetadata.isBrowsable == true })
        assertEquals("Mix 1 · Faros", tree.children("mixes").single().mediaMetadata.title)
    }

    @Test
    fun `tapping a song inside a folder queues the whole folder from that song`() = runTest {
        val recent = tree.children("recent")
        assertEquals(listOf("Ruta 66", "Luz de neón"), recent.map { it.mediaMetadata.title.toString() })

        val (queue, start) = tree.expand(recent[1])!!
        assertEquals(1, start)
        assertEquals(2, queue.size)

        // En "Para ti" la cola cuenta como recomendación para el recomendador.
        val (recommended, _) = tree.expand(tree.children("for-you")[2])!!
        assertTrue(recommended.all { MediaIds.origin(it.mediaId) == PlayOrigin.RECOMMENDATION })
        assertNull(tree.expand(songs[0].let { tree.children("songs").first().buildUpon().setMediaId(MediaIds.track(it.id)).build() }))
    }

    @Test
    fun `search finds your songs first and goes online only when there is nothing`() = runTest {
        assertEquals(listOf("Marea alta"), tree.search("marea").map { it.title })
        assertEquals(emptyList<String>(), catalog.searches)

        assertEquals(listOf("Persiana americana"), tree.search("persiana").map { it.title })
        assertEquals(listOf("persiana"), catalog.searches)
    }
}
