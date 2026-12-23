package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeRemoteTrackRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.TestScope
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineCoverStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val asked = mutableListOf<String>()
    private var answer: (String) -> Int = { 200 }
    private val network = FakeNetworkStatus()

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString()
        asked += url
        val code = answer(url)
        if (code == 0) throw IOException("sin red")
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
            .body(url.toResponseBody()).build()
    }.build()

    private fun store() = OfflineCoverStore(
        directory = File(folder.root, "portadas"),
        client = client,
        downloads = FakeDownloadStore(),
        network = network,
        settings = FakeSettingsRepository(),
        scope = TestScope(),
        missing = MissingCoverFinder({ error("no se busca") }, FakeRemoteTrackRepository()),
    )

    @Test
    fun `a downloaded cover is found in any size and after restarting`() {
        val store = store()
        store.sync(setOf(MUSIC), canFetch = true)

        assertEquals(listOf("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj"), asked)
        assertTrue(store.file("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj")!!.isFile)

        val restarted = store().apply { loadSaved() }
        assertTrue(restarted.file(MUSIC)!!.isFile)
        restarted.sync(setOf(MUSIC), canFetch = true)
        assertEquals("no se vuelve a bajar", 1, asked.size)
    }

    @Test
    fun `a missing size tries the next one`() {
        answer = { if ("hq720" in it || "maxres" in it) 404 else 200 }
        val store = store()
        store.sync(setOf(VIDEO), canFetch = true)

        assertEquals("https://i.ytimg.com/vi/aY3GDkQrXso/sddefault.jpg", store.file(VIDEO)!!.readText())
    }

    @Test
    fun `what failed is asked again and nothing broken is kept`() {
        answer = { 0 }
        val store = store()
        store.sync(setOf(MUSIC), canFetch = true)
        assertNull(store.file(MUSIC))
        assertTrue(File(folder.root, "portadas").listFiles().orEmpty().isEmpty())

        answer = { 200 }
        store.sync(setOf(MUSIC), canFetch = true)
        assertTrue(store.file(MUSIC)!!.isFile)
    }

    @Test
    fun `without a suitable network nothing is fetched, and removing the download removes its cover`() {
        val store = store()
        store.sync(setOf(MUSIC), canFetch = false)
        assertTrue(asked.isEmpty())

        store.sync(setOf(MUSIC), canFetch = true)
        val file = store.file(MUSIC)!!
        store.sync(emptySet(), canFetch = false)
        assertNull(store.file(MUSIC))
        assertTrue(!file.exists())
    }

    @Test
    fun `artwork that is already on the phone is left alone`() {
        val store = store()
        store.sync(setOf("content://media/external/audio/albumart/12"), canFetch = true)
        assertTrue(asked.isEmpty())
    }

    private companion object {
        const val MUSIC = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        const val VIDEO = "https://i.ytimg.com/vi/aY3GDkQrXso/hqdefault.jpg"
    }
}
