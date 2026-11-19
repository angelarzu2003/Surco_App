package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ServiceHealthTest {

    private fun status(
        provider: ProviderId,
        enabled: Boolean = true,
        circuit: CircuitState = CircuitState.CLOSED,
        ok: Int = 0,
        failed: Int = 0,
    ) = ProviderStatus(provider, enabled, circuit, ok, failed, null, 1.0, null, null)

    @Test
    fun `youtube is online while any of its plans works`() {
        val services = ServiceHealth.services(
            listOf(
                status(ProviderId.NEWPIPE, circuit = CircuitState.OPEN),
                status(ProviderId.INNERTUBE, ok = 4),
                status(ProviderId.AUDIUS),
            ),
        )
        assertEquals(
            listOf(ServiceHealth.Service(TrackSource.AUDIUS, ok = true), ServiceHealth.Service(TrackSource.YOUTUBE, ok = true)),
            services,
        )
    }

    @Test
    fun `a service has problems when none of its plans works`() {
        val services = ServiceHealth.services(
            listOf(
                status(ProviderId.NEWPIPE, circuit = CircuitState.OPEN),
                status(ProviderId.INNERTUBE, failed = 5),
                status(ProviderId.YTDLP, circuit = CircuitState.OPEN),
            ),
        )
        assertEquals(listOf(ServiceHealth.Service(TrackSource.YOUTUBE, ok = false)), services)
    }

    @Test
    fun `turned off catalogs and the internal fallback are not shown`() {
        val services = ServiceHealth.services(
            listOf(status(ProviderId.JAMENDO, enabled = false), status(ProviderId.FALLBACK), status(ProviderId.ARCHIVE, failed = 1)),
        )
        assertEquals("un fallo suelto no es un problema", listOf(ServiceHealth.Service(TrackSource.ARCHIVE, ok = true)), services)
    }
}
