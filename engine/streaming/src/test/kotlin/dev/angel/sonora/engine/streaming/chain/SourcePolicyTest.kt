package dev.angel.sonora.engine.streaming.chain

import com.google.crypto.tink.subtle.Ed25519Sign
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.security.SignedEnvelope
import java.util.Base64
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SourcePolicyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val server = MockWebServer()
    private val keys = Ed25519Sign.KeyPair.newKeyPair()
    private val publicKey = Base64.getEncoder().encodeToString(keys.publicKey)
    private val signatures = SignedEnvelope(publicKey, mlDsaKeySha256 = "")

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun signed(payload: String, signer: ByteArray = keys.privateKey): String {
        val bytes = payload.encodeToByteArray()
        val encoder = Base64.getEncoder()
        return """{"payload":"${encoder.encodeToString(bytes)}","signature":"${encoder.encodeToString(Ed25519Sign(signer).sign(bytes))}"}"""
    }

    private fun store(now: () -> Long = { 0L }) = SourcePolicyStore(
        tmp.root.resolve("policy.json"),
        OkHttpClient(),
        StreamingConfig(
            sourcePolicyUrl = server.url("/policy.json").toString(),
            sourcePolicyPublicKey = publicKey,
            sourcePolicyMlDsaKeySha256 = "",
        ),
        Clock { now() },
    )

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun `a signed policy blocks hosts with their subdomains and named providers`() {
        val policy = SourcePolicy.fromSigned(
            signed(
                """{"version":3,"blockedHosts":["Malo.example"],"blockedProviders":["YTDLP","DESCONOCIDO"],"approvedServers":["https://a.example/","http://b.example"]}""",
            ),
            signatures,
        )!!
        assertEquals(3, policy.version)
        assertFalse(policy.allowsHost("malo.example"))
        assertFalse(policy.allowsHost("cdn.malo.example"))
        assertTrue(policy.allowsHost("nomalo.example"))
        assertFalse(policy.allowsProvider(ProviderId.YTDLP))
        assertTrue(policy.allowsProvider(ProviderId.NEWPIPE))
        assertEquals("solo HTTPS", listOf("https://a.example"), policy.approvedServers)
    }

    @Test
    fun `a policy signed by anyone else or altered is ignored`() {
        val other = Ed25519Sign.KeyPair.newKeyPair().privateKey
        assertNull(SourcePolicy.fromSigned(signed("""{"version":9,"blockedProviders":["NEWPIPE"]}""", other), signatures))
        val tampered = signed("""{"version":1}""").replace("payload\":\"", "payload\":\"AA")
        assertNull(SourcePolicy.fromSigned(tampered, signatures))
        assertNull(SourcePolicy.fromSigned("no es json", signatures))
        assertNull(SourcePolicy.fromSigned(signed("""{"sin":"version"}"""), signatures))
    }

    @Test
    fun `the published tool and the key in the app work together`() {
        // Firmado con tools/politica-fuentes y la llave real; si cambia la llave pública, esta prueba lo avisa.
        val fromTool =
            """{"payload":"eyJ2ZXJzaW9uIjowLCJibG9ja2VkSG9zdHMiOltdLCJibG9ja2VkUHJvdmlkZXJzIjpbXSwiYXBwcm92ZWRTZXJ2ZXJzIjpbXX0K",""" +
                """"signature":"FjBZ1KTLHlAgHpVWq5IccXhvgwl2Nl8nmTMKOKHZN6gg/9Wf6nxpDvfrJoXPLaf0gt34FcX1DueytZFMvwVfBQ=="}"""
        // El sobre es de antes de la doble firma: aquí solo se comprueba la llave Ed25519.
        assertEquals(0L, SourcePolicy.fromSigned(fromTool, SignedEnvelope(StreamingConfig().sourcePolicyPublicKey, ""))?.version)
    }

    @Test
    fun `the ML-DSA key in the app is either pending or a whole SHA-256`() {
        assertTrue(Base64.getDecoder().decode(StreamingConfig().sourcePolicyMlDsaKeySha256).size in setOf(0, 32))
    }

    @Test
    fun `without a published policy everything stays allowed`() = runTest {
        answer("", code = 404)
        val store = store()
        store.refreshIfStale()
        assertEquals(SourcePolicy(), store.current)
        assertTrue(UrlPolicy.allows(ProviderId.NEWPIPE, "https://rr1.googlevideo.com/a", StreamingSettings(), store.current))
    }

    @Test
    fun `an unreachable server does not break anything`() = runTest {
        val store = store()
        server.close()
        store.refreshIfStale()
        assertEquals(SourcePolicy(), store.current)
    }

    @Test
    fun `a new policy applies, survives a restart and an older one cannot replace it`() = runTest {
        answer(signed("""{"version":2,"blockedHosts":["malo.example"]}"""))
        var now = 0L
        val first = store { now }
        first.refreshIfStale()
        assertFalse(first.current.allowsHost("malo.example"))
        assertFalse("sigue tras reiniciar", store().current.allowsHost("malo.example"))

        answer(signed("""{"version":1,"blockedHosts":[]}"""))
        now = StreamingConfig().sourcePolicyRefresh.inWholeMilliseconds
        first.refreshIfStale()
        assertFalse("una política vieja no reactiva el servidor", first.current.allowsHost("malo.example"))
    }

    @Test
    fun `it is not asked again until the refresh interval passes`() = runTest {
        answer("", code = 404)
        val store = store()
        store.refreshIfStale()
        store.refreshIfStale()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a blocked host is rejected even for its own provider`() {
        val policy = SourcePolicy(blockedHosts = setOf("googlevideo.com"))
        assertFalse(UrlPolicy.allows(ProviderId.NEWPIPE, "https://rr1.googlevideo.com/a", StreamingSettings(), policy))
    }

    @Test
    fun `the FLAC provider accepts only its configured catalog or finder hosts`() {
        val settings = StreamingSettings(ownedFlacCatalogUrl = "https://catalog.example")

        assertTrue(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://catalog.example/media/song.flac", settings))
        assertFalse(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://flacmusicfinder.top/song.flac", settings))
        assertFalse(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://hostuje.net/song.flac", settings))

        val finderSettings = StreamingSettings()
        assertTrue(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://flacmusicfinder.top/s/track.flac.html", finderSettings))
        assertTrue(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://node.hostuje.info/f-123.html", finderSettings))
        assertFalse(UrlPolicy.allows(ProviderId.OWNED_FLAC, "https://unrelated.example/song.flac", finderSettings))
    }

    @Test
    fun `volunteer servers can be turned off without touching your own service`() {
        val off = StreamingSettings(publicServersAllowed = false)
        assertFalse(UrlPolicy.allows(ProviderId.YTDLP, "https://yt-comp3.chocolatemoo53.com/a", off))
        assertTrue("YouTube directo sigue permitido", UrlPolicy.allows(ProviderId.YTDLP, "https://rr1.googlevideo.com/a", off))
    }
}
