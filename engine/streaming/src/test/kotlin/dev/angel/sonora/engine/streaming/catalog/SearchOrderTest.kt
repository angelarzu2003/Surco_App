package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeRemoteTrackRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Con el mismo texto, a dos personas les salían canciones distintas: la búsqueda de YouTube la contestaba el plan con
 * mejor historial de reproducción de cada teléfono. Donde YouTube Music (NewPipe) había fallado al reproducir, buscaba
 * primero un servidor público de videos, que trae otros resultados.
 */
class SearchOrderTest {

    private class Provider(override val id: ProviderId, private val song: String) : SourceProvider {
        var searchFails = false
        var searches = 0

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searches++
            if (searchFails) throw IOException("YouTube cambió")
            return listOf(RemoteTrack(TrackSource.YOUTUBE, song, song, "Artista", durationMs = 200_000))
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = emptyList()
    }

    /** Una fuente que se queda conectando: no se entera de que la cancelaron. */
    private class Stuck : SourceProvider {
        override val id = ProviderId.AUDIUS
        val release = CountDownLatch(1)
        var searches = 0

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searches++
            release.await(STUCK_S, TimeUnit.SECONDS)
            return emptyList()
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = emptyList()
    }

    private val health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L })

    private fun catalog(vararg providers: SourceProvider) = DefaultOnlineCatalog(
        providers = providers.toSet(),
        settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity()),
        remoteTracks = FakeRemoteTrackRepository(),
        health = health,
        config = StreamingConfig(),
        network = FakeNetworkStatus(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    )

    @Test
    fun `youtube music answers the search even where it failed to play before`() = runBlocking {
        repeat(5) {
            health.recordFailure(ProviderId.NEWPIPE, 1_000, "403")
            health.recordSuccess(ProviderId.YTDLP, 200, null)
        }
        val newPipe = Provider(ProviderId.NEWPIPE, "musica")
        val publicServer = Provider(ProviderId.YTDLP, "videos")

        val found = catalog(newPipe, publicServer).searchIn(TrackSource.YOUTUBE, "canción")

        assertEquals(listOf("musica"), found?.map { it.sourceId })
        assertEquals(0, publicServer.searches)
    }

    @Test
    fun `the public server answers only when youtube music fails`() = runBlocking {
        val newPipe = Provider(ProviderId.NEWPIPE, "musica").apply { searchFails = true }
        val publicServer = Provider(ProviderId.YTDLP, "videos")

        val found = catalog(newPipe, publicServer).searchIn(TrackSource.YOUTUBE, "canción")

        assertEquals(listOf("videos"), found?.map { it.sourceId })
    }

    @Test
    fun `a huge title sent by a public server is cut`() = runBlocking {
        val found = catalog(Provider(ProviderId.YTDLP, "a".repeat(1_000_000))).searchIn(TrackSource.YOUTUBE, "canción")

        assertEquals(500, found?.single()?.title?.length)
    }

    /** Al escribir otra cosa o salir, lo ya encontrado se quedaba hasta que la fuente trabada soltara (13 s; 23/12/2026). */
    @Test
    fun `leaving a search does not wait for a source that is stuck`() = runBlocking {
        val stuck = Stuck()
        val catalog = catalog(Provider(ProviderId.NEWPIPE, "musica"), stuck)
        val startedAt = System.nanoTime()

        val found = catalog.searchProgressive("canción").first { TrackSource.YOUTUBE in it.bySource }

        val waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
        stuck.release.countDown()
        assertEquals(listOf("musica"), found.bySource[TrackSource.YOUTUBE]?.map { it.sourceId })
        assertTrue("esperó $waitedMs ms", waitedMs < TimeUnit.SECONDS.toMillis(STUCK_S) / 2)
    }

    @Test
    fun `asking only youtube does not bother the other sources`() = runBlocking {
        val stuck = Stuck()

        val found = catalog(Provider(ProviderId.NEWPIPE, "musica"), stuck).searchOnly(TrackSource.YOUTUBE, "canción")

        assertEquals(listOf("musica"), found.map { it.sourceId })
        assertEquals(0, stuck.searches)
    }

    private companion object {
        const val STUCK_S = 10L
    }
}
