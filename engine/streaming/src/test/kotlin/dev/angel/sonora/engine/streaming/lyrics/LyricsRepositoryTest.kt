package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.streaming.chain.Clock
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Orden de fuentes de letra sin red: caché, letra incrustada en el archivo y recuerdo de "sin letra". */
class LyricsRepositoryTest {

    private val cache = object : LyricsCache {
        val entries = mutableMapOf<TrackId, CachedLyrics>()
        override suspend fun get(id: TrackId) = entries[id]
        override suspend fun put(id: TrackId, lyrics: CachedLyrics) {
            entries[id] = lyrics
        }
    }
    private var fileText: String? = null
    private val embedded = object : EmbeddedLyricsSource {
        override suspend fun read(track: Track) = fileText
    }
    private val track = testTrack(1)

    private fun repository() = LrcLibLyricsRepository(OkHttpClient(), cache, FakeNetworkStatus(online = false), Clock { NOW }, embedded)

    @Test
    fun `embedded LRC is parsed as synced lyrics and cached as embedded`() = runTest {
        fileText = "[00:01.00]Uno\n[00:03.50]Dos"

        val lyrics = repository().get(track)

        assertEquals(listOf("Uno", "Dos"), lyrics?.synced?.map { it.text })
        assertEquals(LyricsSource.EMBEDDED, lyrics?.source)
        assertEquals(LyricsSource.EMBEDDED, cache.entries.getValue(track.id).source)
    }

    @Test
    fun `embedded text without timestamps is kept as plain lyrics`() = runTest {
        fileText = "Línea uno\nLínea dos"

        val lyrics = repository().get(track)

        assertEquals("Línea uno\nLínea dos", lyrics?.plain)
        assertEquals(emptyList<Any>(), lyrics?.synced)
    }

    @Test
    fun `a remembered miss still checks the file in case it was retagged`() = runTest {
        cache.entries[track.id] = CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = NOW)
        fileText = "Nueva letra"

        assertEquals("Nueva letra", repository().get(track)?.plain)
    }

    @Test
    fun `found lyrics come from the cache without reading the file`() = runTest {
        cache.entries[track.id] = CachedLyrics("[00:01.00]Guardada", null, instrumental = false, found = true, fetchedAtMs = 0)
        fileText = "No debería leerse"

        assertEquals("Guardada", repository().get(track)?.synced?.single()?.text)
    }

    @Test
    fun `offline with nothing cached returns no lyrics and stores nothing`() = runTest {
        assertNull(repository().get(track))
        assertEquals(emptyMap<TrackId, Any>(), cache.entries)
    }

    private companion object {
        const val NOW = 1_000_000_000L
    }
}
