package dev.angel.sonora.engine.streaming.net

import javax.net.ssl.SSLPeerUnverifiedException
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fijación TOFU contra un servidor HTTPS de prueba cuyo certificado se puede cambiar. */
class PinningInterceptorTest {

    private val root = HeldCertificate.Builder().certificateAuthority(0).commonName("raíz de prueba").build()
    private var server = MockWebServer()
    private var pins = emptySet<String>()

    private fun serve(leaf: HeldCertificate) {
        server.close()
        server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(leaf, root.certificate).build().sslSocketFactory())
        server.enqueue(MockResponse.Builder().body("ok").build())
        server.start()
    }

    private fun leaf() = HeldCertificate.Builder().signedBy(root).addSubjectAlternativeName(HOST).build()

    private fun call(): String {
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(root.certificate).build()
        val client = OkHttpClient.Builder()
            .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
            .addNetworkInterceptor(PinningInterceptor(pins = { pins }, remember = { pins = it }))
            .build()
        return client.newCall(Request.Builder().url(url()).build()).execute().use { it.body.string() }
    }

    /** Siempre "localhost": el nombre que da el servidor de prueba depende de la máquina. */
    private fun url() = server.url("/v1/health").newBuilder().host(HOST).build()

    @After
    fun tearDown() = server.close()

    @Test
    fun `first connection pins the chain, the same key keeps working and a new key is refused`() {
        val first = leaf()
        serve(first)
        assertEquals("ok", call())
        assertEquals(2, pins.size) // hoja + intermedia (respaldo)
        assertTrue(pins.all { it.startsWith("sha256/") })

        serve(first)
        assertEquals("ok", call())

        // Otra clave y otra raíz: alguien en medio con su propio certificado.
        val otherRoot = HeldCertificate.Builder().certificateAuthority(0).build()
        val impostor = HeldCertificate.Builder().signedBy(otherRoot).addSubjectAlternativeName(HOST).build()
        server.close()
        server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(impostor, otherRoot.certificate).build().sslSocketFactory())
        server.enqueue(MockResponse.Builder().body("secreto").build())
        server.start()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(otherRoot.certificate).build()
        val client = OkHttpClient.Builder()
            .sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
            .addNetworkInterceptor(PinningInterceptor(pins = { pins }, remember = { pins = it }))
            .build()
        assertThrows(SSLPeerUnverifiedException::class.java) {
            client.newCall(Request.Builder().url(url()).build()).execute().close()
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a renewed leaf from the same intermediate still passes thanks to the backup pin`() {
        serve(leaf())
        call()
        serve(leaf()) // hoja nueva (otra clave), misma raíz
        assertEquals("ok", call())
    }

    private companion object {
        const val HOST = "localhost"
    }
}
