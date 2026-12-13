package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Los vectores del portero (`F:\IA\portero\prueba\vectores_cifrado.json`, llaves desechables). */
private object Vectors {
    private val root: JsonObject = Json.parseToJsonElement(
        checkNotNull(Vectors::class.java.getResource("/ia/vectores_cifrado.json")).readText(),
    ).jsonObject

    private fun text(section: String, name: String) = root.getValue(section).jsonObject.getValue(name).jsonPrimitive.content

    val privateKey: PrivateKey = KeyFactory.getInstance("RSA")
        .generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(text("oaep", "privada_pkcs8_b64"))))
    val wrappedB64 = text("oaep", "cifrado_b64")
    val aesKey = hex(text("oaep", "claro_hex"))
    val version = text("aes", "version")
    val file = text("aes", "archivo")
    val aad = text("aes", "aad")
    val encrypted: ByteArray = Base64.getDecoder().decode(text("aes", "archivo_b64"))
    val plain = text("aes", "claro_utf8")

    private fun hex(text: String) = text.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

class IaCryptoTest {

    @Test
    fun `the phone key opens what the portero sent`() {
        assertArrayEquals(Vectors.aesKey, IaCrypto.unwrapKey(Vectors.privateKey, Base64.getDecoder().decode(Vectors.wrappedB64)))
    }

    @Test
    fun `a tower decrypts with its key and its version and file`() {
        assertEquals(Vectors.aad, IaCrypto.aad(Vectors.version, Vectors.file))
        assertTrue(IaCrypto.isEncrypted(Vectors.encrypted))
        val buffer = IaCrypto.decrypt(Vectors.encrypted, Vectors.aesKey, Vectors.aad)
        assertTrue(buffer.isDirect)
        assertEquals(Vectors.plain, ByteArray(buffer.remaining()).also { buffer.get(it) }.toString(Charsets.UTF_8))
    }

    @Test
    fun `another version, another file or one changed byte does not open`() {
        for (aad in listOf("otra-version/${Vectors.file}", "${Vectors.version}/cancion.tflite")) {
            assertRejected { IaCrypto.decrypt(Vectors.encrypted, Vectors.aesKey, aad) }
        }
        val changed = Vectors.encrypted.copyOf().also { it[it.size - 20] = (it[it.size - 20] + 1).toByte() }
        assertRejected { IaCrypto.decrypt(changed, Vectors.aesKey, Vectors.aad) }
        val otherKey = Vectors.aesKey.copyOf().also { it[0] = (it[0] + 1).toByte() }
        assertRejected { IaCrypto.decrypt(Vectors.encrypted, otherKey, Vectors.aad) }
    }

    @Test
    fun `a plain tflite is not taken as encrypted`() {
        assertFalse(IaCrypto.isEncrypted("TFL3 un modelo sin cifrar, más largo que la cabecera".toByteArray()))
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            fail("debía rechazarse")
        } catch (_: AEADBadTagException) {
            // lo esperado
        }
    }
}

class IaManifestEncryptionTest {
    private fun manifest(encryption: String?) = IaManifest.parse(
        """{"formato": 1, "version": "v1", "tamanos": {"historial": 50, "dim_entrada": 128, "dim_salida": 256,
            "escalones_tiempo": 64, "lote_canciones": 500}${encryption?.let { ", \"cifrado\": $it" }.orEmpty()}}""",
    )

    private fun cifrado(formato: Int = 1, portero: String = "https://surco-portero.cuenta.workers.dev/llave") =
        """{"formato": $formato, "archivos": ["usuario.tflite", "cancion.tflite"], "portero": "$portero"}"""

    @Test
    fun `a model without encryption works as today`() {
        assertNull(manifest(null)!!.encryption)
    }

    @Test
    fun `an encrypted model lists its towers and its portero`() {
        val encryption = manifest(cifrado())!!.encryption!!
        assertEquals(listOf("usuario.tflite", "cancion.tflite"), encryption.files)
        assertNull(encryption.problem())
    }

    @Test
    fun `an unknown format or a portero that is not workers dev is not used`() {
        assertTrue(manifest(cifrado(formato = 2))!!.encryption!!.problem()!!.contains("formato 2"))
        val bad = listOf(
            "http://surco-portero.cuenta.workers.dev/llave",
            "https://surco-portero.cuenta.workers.dev/otra",
            "https://evil.example.com/llave",
            "https://workers.dev.example.com/llave",
            "https://surco-portero.cuenta.workers.dev:8443/llave",
            "https://user@surco-portero.cuenta.workers.dev/llave",
            "https://surco-portero.cuenta.workers.dev/llave?x=1",
        )
        bad.forEach { assertTrue(it, manifest(cifrado(portero = it))!!.encryption!!.problem() != null) }
    }
}

class IaKeyBrokerTest {
    private val dir: File = Files.createTempDirectory("ia_llaves").toFile()
    private var now = 1_000_000_000L
    private val sent = mutableListOf<String>()
    private var reply: () -> IaPorteroReply = { IaPorteroReply(200, """{"version":"v1","llave":"${Vectors.wrappedB64}"}""") }

    private val device = object : IaDeviceKey {
        var resets = 0
        var unwrapError: Exception? = null

        override fun chain() = listOf(byteArrayOf(1, 2, 3), byteArrayOf(4, 5))

        override fun unwrap(wrapped: ByteArray): ByteArray {
            unwrapError?.let { throw it }
            return IaCrypto.unwrapKey(Vectors.privateKey, wrapped)
        }

        override fun reset() {
            resets++
        }
    }

    private val portero = object : IaPortero {
        override suspend fun post(url: String, json: String): IaPorteroReply {
            sent += json
            return reply()
        }
    }

    private val broker = IaKeyBroker(dir, device, portero) { now }

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun fetch() = runBlocking { broker.fetch("v1", "https://p.cuenta.workers.dev/llave") }

    @Test
    fun `the key arrives, is kept wrapped and opens with the phone key`() {
        assertTrue(fetch() is IaKeyBroker.Fetch.Ready)
        assertEquals(IaKeyStatus.Ready, broker.status("v1"))
        assertArrayEquals(Vectors.aesKey, broker.aesKey("v1"))
        // Se guarda tal cual llegó: sigue cifrada para el chip.
        assertEquals(Vectors.wrappedB64, File(dir, "v1.llave").readText())
        // Lo que se mandó: la versión y la cadena en base64, hoja primero.
        val body = Json.parseToJsonElement(sent.single()).jsonObject
        assertEquals("v1", body.getValue("version").jsonPrimitive.content)
        assertEquals(listOf("AQID", "BAU="), body.getValue("cadena").jsonArray.map { it.jsonPrimitive.content })
        // Con la llave guardada no se vuelve a preguntar.
        assertTrue(fetch() is IaKeyBroker.Fetch.Skipped)
        assertEquals(1, sent.size)
    }

    @Test
    fun `a rejection is remembered for a day`() {
        reply = { IaPorteroReply(403, """{"motivo":"teléfono modificado (bootloader o arranque)"}""") }
        val outcome = fetch()
        assertTrue(outcome is IaKeyBroker.Fetch.Rejected)
        assertEquals(IaKeyStatus.Rejected("teléfono modificado (bootloader o arranque)"), broker.status("v1"))
        assertNull(broker.aesKey("v1"))
        now += IaKeyBroker.REJECTION_MS - 1
        assertTrue(fetch() is IaKeyBroker.Fetch.Skipped)
        assertEquals(1, sent.size)
        now += 2
        fetch()
        assertEquals(2, sent.size)
    }

    @Test
    fun `a server error or no network leaves it pending and retries later`() {
        reply = { IaPorteroReply(500, "{}") }
        assertTrue(fetch() is IaKeyBroker.Fetch.Failed)
        assertEquals(IaKeyStatus.Pending, broker.status("v1"))
        assertTrue(fetch() is IaKeyBroker.Fetch.Skipped)
        now += IaKeyBroker.RETRY_MS
        reply = { throw IOException("sin red") }
        assertTrue(fetch() is IaKeyBroker.Fetch.Failed)
        assertEquals(IaKeyStatus.Pending, broker.status("v1"))
        assertEquals(2, sent.size)
    }

    @Test
    fun `a key for another phone key is dropped and asked again`() {
        fetch()
        device.unwrapError = BadPaddingException("otra llave")
        assertNull(broker.aesKey("v1"))
        assertEquals(IaKeyStatus.Pending, broker.status("v1"))
    }

    @Test
    fun `an answer that does not open or is for another version is not kept`() {
        reply = { IaPorteroReply(200, """{"version":"otra","llave":"${Vectors.wrappedB64}"}""") }
        assertTrue(fetch() is IaKeyBroker.Fetch.Failed)
        now += IaKeyBroker.RETRY_MS
        reply = { IaPorteroReply(200, """{"version":"v1","llave":"AAAA"}""") }
        assertTrue(fetch() is IaKeyBroker.Fetch.Failed)
        assertFalse(File(dir, "v1.llave").exists())
    }

    @Test
    fun `odd versions never become file names`() {
        assertFalse(IaKeyBroker.validVersion(".."))
        assertFalse(IaKeyBroker.validVersion("a/b"))
        assertTrue(IaKeyBroker.validVersion("2026-12-10-paso640k"))
        assertTrue(runBlocking { broker.fetch("../x", "https://p.cuenta.workers.dev/llave") } is IaKeyBroker.Fetch.Failed)
        assertTrue(sent.isEmpty())
    }
}
