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
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.engine.streaming.chain.Clock
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/** En Audius, la cuenta sin verificar "Bad Bunny" (@BadBunnye) salía como la mejor calidad de "Tití Me Preguntó". */
class QualityOptionsOfficialTest {

    private class Source(override val id: ProviderId, private val found: RemoteTrack?, private val url: String) : SourceProvider {
        override fun isEnabled(settings: StreamingSettings) = true

        override suspend fun search(query: String, limit: Int) = listOfNotNull(found)

        override suspend fun resolve(track: RemoteTrack) = listOf(StreamCandidate(id, url, "audio/mpeg", 320, sizeBytes = 1))
    }

    private fun audius(official: Boolean) = Source(
        ProviderId.AUDIUS,
        RemoteTrack(TrackSource.AUDIUS, "a1", "TITI ME PREGUNTO", "Bad Bunny", durationMs = 244_000, official = official),
        "https://creatornode.audius.co/tracks/a1",
    )

    private fun youtube(found: Boolean) = Source(
        ProviderId.NEWPIPE,
        RemoteTrack(TrackSource.YOUTUBE, "juRFjpB5Ppg", "Tití Me Preguntó", "Bad Bunny", durationMs = 244_000).takeIf { found },
        "https://rr1.googlevideo.com/videoplayback?id=juRFjpB5Ppg",
    )

    private fun finder(vararg providers: SourceProvider) = DefaultQualityOptionsFinder(
        providers = providers.toSet(),
        settings = CurrentSettings(FakeSettingsRepository(), FakeDeviceIntegrity()),
        library = FakeLibraryRepository(),
        health = ProviderHealth(FakeProviderHealthStore(), ResilienceConfig(), Clock { 0L }),
        network = FakeNetworkStatus(),
        client = OkHttpClient(),
        config = StreamingConfig(),
        policy = OpenSourcePolicy,
    )

    private suspend fun providersFound(vararg providers: SourceProvider) =
        finder(*providers).find("Tití Me Preguntó", "Bad Bunny", 244_000).map { it.candidate.provider }.toSet()

    @Test
    fun `an unverified account is not offered when the official release is there`() = runTest {
        assertEquals(setOf(ProviderId.NEWPIPE), providersFound(youtube(found = true), audius(official = false)))
    }

    @Test
    fun `a verified account stays next to the official release`() = runTest {
        assertEquals(setOf(ProviderId.NEWPIPE, ProviderId.AUDIUS), providersFound(youtube(found = true), audius(official = true)))
    }

    @Test
    fun `an artist that is only on audius keeps its songs`() = runTest {
        assertEquals(setOf(ProviderId.AUDIUS), providersFound(youtube(found = false), audius(official = false)))
    }
}
