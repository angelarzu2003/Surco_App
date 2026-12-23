package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.streaming.chain.Clock
import java.io.IOException
import kotlinx.coroutines.test.runTest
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
        override suspend fun forgetMissing() {
            entries.values.removeAll { !it.found }
        }
    }
    private var fileText: String? = null
    private val embedded = object : EmbeddedLyricsSource {
        override suspend fun read(track: Track) = fileText
    }
    private val track = testTrack(1)

    private val settings = FakeSettingsRepository()

    private fun repository(vararg providers: OnlineLyricsProvider) = ChainedLyricsRepository(
        cache,
        FakeNetworkStatus(online = providers.isNotEmpty()),
        Clock { NOW },
        embedded,
        settings,
        providers.toSet(),
    )

    private fun provider(id: LyricsSource, answer: () -> FoundLyrics?) = object : OnlineLyricsProvider {
        override val source = id
        override suspend fun find(track: Track) = answer()
    }

    private val plainLrcLib = provider(LyricsSource.LRCLIB) { FoundLyrics(null, "Solo texto") }
    private val syncedPlus = provider(LyricsSource.LYRICS_PLUS) { FoundLyrics("[00:01.00]Con tiempo", null) }

    @Test
    fun `a synced source wins over plain text from the one before`() = runTest {
        assertEquals(LyricsSource.LYRICS_PLUS, repository(plainLrcLib, syncedPlus).get(track)?.source)
    }

    /** Un Wi-Fi público contesta su página de acceso: antes se dejaba de buscar en las demás fuentes. */
    @Test
    fun `a source that answers something else does not stop the next one`() = runTest {
        val broken = provider(LyricsSource.LRCLIB) { throw IllegalArgumentException("Unexpected JSON token: <html>") }
        assertEquals(LyricsSource.LYRICS_PLUS, repository(broken, syncedPlus).get(track)?.source)
        cache.entries.clear()
        assertNull(repository(broken).get(track))
        assertEquals("no se recuerda como \"sin letra\"", 0, cache.entries.size)
    }

    private val linesLrcLib = provider(LyricsSource.LRCLIB) { FoundLyrics("[00:01.00]Por línea", null) }
    private val wordsPlus = provider(LyricsSource.LYRICS_PLUS) { FoundLyrics("[00:01.00]<00:01.00>Por <00:01.50>palabra", null) }

    @Test
    fun `lyrics with the time of each word win over the ones by line`() = runTest {
        assertEquals("Por palabra", repository(linesLrcLib, wordsPlus).get(track)?.synced?.single()?.text)
    }

    @Test
    fun `without word times the first one by line stays`() = runTest {
        assertEquals(LyricsSource.LRCLIB, repository(linesLrcLib, syncedPlus).get(track)?.source)
    }

    @Test
    fun `lyrics saved by line move to word times on their own`() = runTest {
        cache.entries[track.id] = CachedLyrics("[00:01.00]Por línea", null, instrumental = false, found = true, fetchedAtMs = NOW)

        assertEquals("Por palabra", repository(linesLrcLib, wordsPlus).get(track)?.synced?.single()?.text)
    }

    @Test
    fun `plain text is used when no other source has it, even if one fails`() = runTest {
        val down = provider(LyricsSource.LYRICS_PLUS) { throw IOException("caída") }
        assertEquals("Solo texto", repository(plainLrcLib, down).get(track)?.plain)
    }

    @Test
    fun `a source turned off in settings is not asked`() = runTest {
        settings.setLyricsSources(listOf(LyricsSource.LRCLIB))
        assertEquals(LyricsSource.LRCLIB, repository(plainLrcLib, syncedPlus).get(track)?.source)
    }

    @Test
    fun `nothing found with one source down is not remembered`() = runTest {
        val none = provider(LyricsSource.LRCLIB) { null }
        val down = provider(LyricsSource.LYRICS_PLUS) { throw IOException("caída") }
        assertNull(repository(none, down).get(track))
        assertEquals(emptyMap<TrackId, Any>(), cache.entries)
    }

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

    @Test
    fun `a recent miss waits a day before asking again, unless the user asks to search again`() = runTest {
        var asked = 0
        val counting = provider(LyricsSource.LRCLIB) {
            asked++
            FoundLyrics(null, "Ya subieron la letra")
        }
        cache.entries[track.id] = CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = NOW - HOURS_23)

        assertNull(repository(counting).get(track))
        assertEquals(0, asked)
        assertEquals("Ya subieron la letra", repository(counting).refresh(track)?.plain)
        assertEquals(1, asked)
    }

    @Test
    fun `a miss older than a day is asked again on its own`() = runTest {
        cache.entries[track.id] = CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = NOW - HOURS_25)

        assertEquals("Solo texto", repository(plainLrcLib).get(track)?.plain)
    }

    private fun savedPlain(ageMs: Long, source: LyricsSource = LyricsSource.LRCLIB) =
        CachedLyrics(null, "Solo texto", instrumental = false, found = true, fetchedAtMs = NOW - ageMs, source = source)

    @Test
    fun `saved plain lyrics are replaced by synced ones after a few days`() = runTest {
        cache.entries[track.id] = savedPlain(HOURS_25 * 3)
        assertEquals("Con tiempo", repository(plainLrcLib, syncedPlus).get(track)?.synced?.single()?.text)
        assertEquals(LyricsSource.LYRICS_PLUS, cache.entries.getValue(track.id).source)
    }

    @Test
    fun `saved plain lyrics stay when there is nothing better, and wait again`() = runTest {
        cache.entries[track.id] = savedPlain(HOURS_25 * 3)
        val none = provider(LyricsSource.LRCLIB) { null }
        assertEquals("Solo texto", repository(none).get(track)?.plain)
        assertEquals(NOW, cache.entries.getValue(track.id).fetchedAtMs)
    }

    @Test
    fun `recent plain lyrics and the ones inside the file are not searched again`() = runTest {
        cache.entries[track.id] = savedPlain(HOURS_25)
        assertEquals("Solo texto", repository(syncedPlus).get(track)?.plain)
        cache.entries[track.id] = savedPlain(HOURS_25 * 3, LyricsSource.EMBEDDED)
        assertEquals("Solo texto", repository(syncedPlus).get(track)?.plain)
    }

    private companion object {
        const val NOW = 1_000_000_000L
        const val HOURS_23 = 23L * 60 * 60 * 1000
        const val HOURS_25 = 25L * 60 * 60 * 1000
    }
}
