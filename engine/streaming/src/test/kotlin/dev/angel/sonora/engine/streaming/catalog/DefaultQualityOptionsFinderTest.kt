package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultQualityOptionsFinderTest {

    @Test
    fun `regular quality search still queries every non FLAC source`() = runTest {
        val sources = providers()
        val options = finder(sources).find("Song", "Artist", DURATION_MS)

        assertEquals(
            setOf(ProviderId.AUDIUS, ProviderId.JAMENDO, ProviderId.ARCHIVE, ProviderId.NEWPIPE),
            options.mapTo(mutableSetOf()) { it.candidate.provider },
        )
        assertEquals(0, sources.single { it.id == ProviderId.OWNED_FLAC }.searchCalls)
        sources.filter { it.id != ProviderId.OWNED_FLAC }.forEach { assertEquals(1, it.searchCalls) }
    }

    @Test
    fun `FLAC lookup queries only the owned FLAC source`() = runTest {
        val sources = providers()
        val options = finder(sources).findFlac("Song", "Artist", DURATION_MS)

        assertEquals(listOf(ProviderId.OWNED_FLAC), options.map { it.candidate.provider })
        assertEquals(1, sources.single { it.id == ProviderId.OWNED_FLAC }.searchCalls)
        sources.filter { it.id != ProviderId.OWNED_FLAC }.forEach { assertEquals(0, it.searchCalls) }
    }

    @Test
    fun `one failing provider does not suppress results from the others`() = runTest {
        val sources = providers().filter { it.id != ProviderId.OWNED_FLAC }
        sources.single { it.id == ProviderId.AUDIUS }.failSearch = true

        val options = finder(sources).find("Song", "Artist", DURATION_MS)

        assertEquals(
            setOf(ProviderId.JAMENDO, ProviderId.ARCHIVE, ProviderId.NEWPIPE),
            options.mapTo(mutableSetOf()) { it.candidate.provider },
        )
    }

    @Test
    fun `FLAC lookup reports missing catalog configuration instead of not found`() = runTest {
        val failure = runCatching {
            finder(providers().filter { it.id != ProviderId.OWNED_FLAC }).findFlac("Song", "Artist", DURATION_MS)
        }.exceptionOrNull()

        assertTrue(failure is IOException)
    }

    private fun finder(sources: List<TestSourceProvider>): DefaultQualityOptionsFinder {
        val config = StreamingConfig(ownedFlacCatalogUrl = "https://catalog.example")
        return DefaultQualityOptionsFinder(
            providers = sources.toSet(),
            settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity(), config),
            library = FakeLibraryRepository(),
            health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L }),
            network = FakeNetworkStatus(),
            client = OkHttpClient(),
            config = config,
            policy = OpenSourcePolicy,
        )
    }

    private fun providers() = listOf(
        TestSourceProvider(ProviderId.AUDIUS),
        TestSourceProvider(ProviderId.JAMENDO),
        TestSourceProvider(ProviderId.ARCHIVE),
        TestSourceProvider(ProviderId.NEWPIPE),
        TestSourceProvider(ProviderId.OWNED_FLAC),
    )

    private class TestSourceProvider(override val id: ProviderId) : SourceProvider {
        var searchCalls = 0
        var failSearch = false

        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> {
            searchCalls++
            if (failSearch) throw IOException("test provider failure")
            return listOf(
                RemoteTrack(
                    source = requireNotNull(id.source),
                    sourceId = id.key,
                    title = "Song",
                    artist = "Artist",
                    durationMs = DURATION_MS,
                ),
            )
        }

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> = listOf(
            StreamCandidate(
                provider = id,
                url = mediaUrl(id),
                mimeType = if (id == ProviderId.OWNED_FLAC) "audio/flac" else "audio/mpeg",
                bitrateKbps = if (id == ProviderId.OWNED_FLAC) null else 320,
                sampleRateHz = if (id == ProviderId.OWNED_FLAC) 44_100 else null,
                bitDepth = if (id == ProviderId.OWNED_FLAC) 16 else null,
                sizeBytes = 1_000,
            ),
        )
    }

    private companion object {
        const val DURATION_MS = 180_000L

        fun mediaUrl(id: ProviderId): String = when (id) {
            ProviderId.AUDIUS -> "https://audio.example/song"
            ProviderId.JAMENDO -> "https://audio.jamendo.com/song"
            ProviderId.ARCHIVE -> "https://archive.org/download/song"
            ProviderId.NEWPIPE -> "https://rr1.googlevideo.com/song"
            ProviderId.OWNED_FLAC -> "https://catalog.example/media/song.flac"
            else -> error("Unexpected test provider: $id")
        }
    }
}
