package dev.angel.sonora.update

import java.io.IOException
import java.util.concurrent.TimeUnit
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/** Un APK que llega despacio: con el límite total de antes se cortaba; ahora termina mientras sigan llegando datos. */
class SlowUpdateDownloadTest {

    private val server = MockWebServer()
    private val apk = ByteArray(64 * 1024) { it.toByte() }

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun slowly() = server.enqueue(
        // 64 KB a 16 KB cada 400 ms: unos 1,6 s en total, más que el límite de 1 s del cliente de abajo.
        MockResponse.Builder().body(Buffer().write(apk)).throttleBody(16 * 1024L, 400, TimeUnit.MILLISECONDS).build(),
    )

    private fun download(client: OkHttpClient): ByteArray =
        client.newCall(Request.Builder().url(server.url("/Sonora.apk")).build()).execute().use { it.body.bytes() }

    @Test
    fun `the old total limit cut a slow download`() {
        slowly()
        val withLimit = OkHttpClient.Builder().callTimeout(1, TimeUnit.SECONDS).build()
        assertThrows(IOException::class.java) { download(withLimit) }
    }

    @Test
    fun `a slow download now finishes complete`() {
        slowly()
        val withLimit = OkHttpClient.Builder().callTimeout(1, TimeUnit.SECONDS).build()
        assertEquals(apk.size, download(GitHubUpdateNotice.withoutTotalLimit(withLimit)).size)
    }
}
