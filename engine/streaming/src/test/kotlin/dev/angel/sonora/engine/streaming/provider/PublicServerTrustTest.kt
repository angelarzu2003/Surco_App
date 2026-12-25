package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.engine.streaming.chain.OpenSourcePolicy
import dev.angel.sonora.engine.streaming.chain.UrlPolicy
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicServerTrustTest {

    @Test
    fun `a server on a shared domain is trusted alone, not the whole domain`() {
        assertEquals("yo.duckdns.org", PublicInstances.registrableDomain("https://yo.duckdns.org"))
        assertEquals("yo.github.io", PublicInstances.registrableDomain("https://yo.github.io"))
        assertEquals("yo.pages.dev", PublicInstances.registrableDomain("https://yo.pages.dev"))
        assertEquals("yo.onrender.com", PublicInstances.registrableDomain("https://yo.onrender.com"))
        assertEquals("yo.duckdns.org", PublicInstances.registrableDomain("https://cdn.yo.duckdns.org"))
    }

    @Test
    fun `every server Sonora ships with keeps working as before`() {
        assertEquals("chocolatemoo53.com", PublicInstances.registrableDomain("https://yt.chocolatemoo53.com"))
        assertEquals("nadeko.net", PublicInstances.registrableDomain("https://inv.nadeko.net"))
        assertEquals("nerdvpn.de", PublicInstances.registrableDomain("https://invidious.nerdvpn.de"))
    }

    @Test
    fun `a normal server keeps its sibling subdomains, as Invidious needs`() {
        assertEquals("example.com", PublicInstances.registrableDomain("https://yt.example.com"))
        assertEquals("example.co.uk", PublicInstances.registrableDomain("https://inv.example.co.uk"))
    }

    @Test
    fun `audio from another user of a shared domain is rejected`() {
        val instances = StreamingConfig(invidiousFallback = listOf("https://bueno.duckdns.org"))
        PublicInstances(OkHttpClient(), instances, OpenSourcePolicy)
        assertTrue(UrlPolicy.allows(ProviderId.YTDLP, "https://bueno.duckdns.org/a", StreamingSettings()))
        assertFalse(UrlPolicy.allows(ProviderId.YTDLP, "https://malo.duckdns.org/a", StreamingSettings()))
    }

    @Test
    fun `a server that hangs rests, so the next song does not wait for it again`() = runBlocking {
        val config = StreamingConfig(invidiousFallback = listOf("https://colgado.com", "https://bueno.com"))
        val offline = OkHttpClient.Builder().addInterceptor { throw IOException("sin lista oficial") }.build()
        val instances = PublicInstances(offline, config, OpenSourcePolicy).apply { hungAfterMs = 0 }
        assertEquals("https://colgado.com", instances.use(PublicService.INVIDIOUS) { it })

        withTimeoutOrNull(20) { instances.use(PublicService.INVIDIOUS) { awaitCancellation() } }

        assertEquals("https://bueno.com", instances.use(PublicService.INVIDIOUS) { it })
    }

    @Test
    fun `an internet list cannot point at the local network`() {
        listOf("https://192.168.1.1", "https://localhost", "https://router.local", "https://[::1]", "https://intranet").forEach {
            assertFalse(it, PublicInstances.isPublicHost(it))
        }
        assertTrue(PublicInstances.isPublicHost("https://inv.nadeko.net"))
    }
}
