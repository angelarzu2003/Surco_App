package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.testing.FakeNetworkStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamWarmupTest {

    private class CountingResolver : StreamResolver {
        var prepared = 0

        override suspend fun prepare() {
            prepared++
        }

        override suspend fun resolve(source: TrackSource, sourceId: String): ResolvedStream = error("no se usa")

        override fun reportPlaybackFailure(source: TrackSource, sourceId: String, error: String?) = Unit

        override suspend fun prefetch(items: List<Pair<TrackSource, String>>) = Unit

        override fun lastServed(source: TrackSource, sourceId: String): ResolvedStream? = null
    }

    private val resolver = CountingResolver()

    // El ámbito de la prueba (no backgroundScope): advanceUntilIdle no ejecuta lo que corre en segundo plano.
    private fun TestScope.warmup(network: FakeNetworkStatus) = StreamWarmup(resolver, network, this)

    @Test
    fun `it waits for network and then prepares only once however many times it starts`() = runTest {
        val network = FakeNetworkStatus(online = false)
        val warmup = warmup(network)
        warmup.start()
        warmup.start()
        advanceUntilIdle()
        assertEquals(0, resolver.prepared)

        network.canStream.value = true
        advanceUntilIdle()
        warmup.start()
        advanceUntilIdle()
        assertEquals(1, resolver.prepared)
    }
}
