package dev.angel.sonora.core.data.library

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.domain.model.TrackFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalTrackSyncTest : DatabaseTest() {

    @Test
    fun `first scan adds everything`() = runTest {
        val result = sync.replace(listOf(entity("1"), entity("2"), entity("3")))
        assertEquals(3, result.trackCount)
        assertEquals(3, result.added)
        assertEquals(0, result.removed)
    }

    @Test
    fun `rescan keeps ids of existing songs, adds new ones and removes missing ones`() = runTest {
        val before = seed(entity("1"), entity("2"), entity("3"))
        val result = sync.replace(listOf(entity("1", title = "Renombrada"), entity("3"), entity("4")))

        assertEquals(1, result.added)
        assertEquals(1, result.removed)
        val after = library.observeTracks(TrackFilter.All).first()
        assertEquals(setOf("1", "3", "4"), after.map { it.uri.substringAfterLast('/') }.toSet())
        // Mismo id → las listas y el historial siguen apuntando a la canción.
        assertEquals(before[0].id, after.first { it.uri.endsWith("/1") }.id)
        assertEquals("Renombrada", after.first { it.uri.endsWith("/1") }.title)
    }

    @Test
    fun `a song deleted from the phone also leaves its playlists`() = runTest {
        val (a, b) = seed(entity("1"), entity("2"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id, b.id), allowDuplicates = false)

        sync.replace(listOf(entity("1")))

        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `a file with an endless title does not stop the library from opening`() = runTest {
        sync.replace(listOf(entity("1", title = "a".repeat(3_000_000)), entity("2")))

        val songs = library.observeTracks(TrackFilter.All).first()
        assertEquals(2, songs.size)
        assertEquals(1_000, songs.maxOf { it.title.length })
    }

    @Test
    fun `a checked cover stays while its file and the one that lends it are the same`() = runTest {
        val unchecked = PhoneCover.unchecked(1)
        fun scanned(id: String) = entity(id).copy(artworkUri = unchecked)
        suspend fun covers() = library.observeTracks(TrackFilter.All).first().associate { it.uri.substringAfterLast('/') to it.artworkUri }
        sync.replace(listOf(scanned("1"), scanned("2"), scanned("3")))
        db.trackDao().setCheckedCover(listOf("1", "2"), PhoneCover.of("1"))
        db.trackDao().setCheckedCover(listOf("3"), null)

        sync.replace(listOf(scanned("1"), scanned("2"), scanned("3")))
        assertEquals(mapOf("1" to PhoneCover.of("1"), "2" to PhoneCover.of("1"), "3" to null), covers())

        // Se borró la canción que prestaba la portada, y a la otra le cambiaron el archivo: se revisan de nuevo.
        sync.replace(listOf(scanned("2"), scanned("3").copy(sizeBytes = 5)))
        assertEquals(mapOf("2" to unchecked, "3" to unchecked), covers())
    }

    private fun fromFolder(sourceId: String) = entity(sourceId).copy(uri = "content://docs/tree/primary%3AMusic/document/$sourceId")

    @Test
    fun `the same file reached through a chosen folder keeps its playlists and id`() = runTest {
        val (a) = seed(entity("1"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id), allowDuplicates = false)

        val result = sync.replace(listOf(fromFolder("primary%3AMusic%2Fa.mp3")))

        assertEquals(0, result.added)
        assertEquals(0, result.removed)
        val after = library.observeTracks(TrackFilter.All).first().single()
        assertEquals(a.id, after.id)
        assertTrue(after.uri.startsWith("content://docs/"))
        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `what cannot be reached right now is kept instead of deleted`() = runTest {
        val (a) = seed(entity("1"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(a.id), allowDuplicates = false)

        val result = sync.replace(emptyList()) { uri -> uri.startsWith("content://media/") }

        assertEquals(0, result.removed)
        assertEquals(listOf(a.id), playlists.getEntries(playlist).map { it.track.id })
    }

    private fun onCard(sourceId: String) = entity(sourceId).copy(volume = CARD)

    @Test
    fun `taking the memory card out hides its songs but keeps their likes and lists until it is back`() = runTest {
        val (inPhone, inCard) = seed(entity("1"), onCard("2"))
        val playlist = playlists.create("Favoritas")
        playlists.addTracks(playlist, listOf(inPhone.id, inCard.id), allowDuplicates = false)
        library.setLiked(inCard.id, true)

        val out = sync.replace(listOf(entity("1")), away = setOf(CARD))

        assertEquals(0, out.removed)
        assertEquals(listOf(inPhone.id), library.observeTracks(TrackFilter.All).first().map { it.id })
        assertEquals(listOf(inPhone.id, inCard.id), playlists.getEntries(playlist).map { it.track.id })
        assertEquals(listOf(inCard.id), library.observeTracks(TrackFilter.Liked).first().map { it.id })

        // De vuelta: Android pudo darle otro número al mismo archivo.
        val back = sync.replace(listOf(entity("1"), onCard("77")))

        assertEquals(0 to 0, back.added to back.removed)
        assertEquals(setOf(inPhone.id, inCard.id), library.observeTracks(TrackFilter.All).first().map { it.id }.toSet())
        assertEquals(listOf(inPhone.id, inCard.id), playlists.getEntries(playlist).map { it.track.id })
    }

    @Test
    fun `a song deleted from a card that is in place is deleted, and another file of the same size is another song`() = runTest {
        val (song) = seed(onCard("2"))
        val result = sync.replace(listOf(onCard("3").copy(durationMs = 1_234)))
        assertEquals(1 to 1, result.added to result.removed)
        assertTrue(library.observeTracks(TrackFilter.All).first().none { it.id == song.id })
    }

    @Test
    fun `a card is waited for thirty days, counted from the last time it was seen`() {
        val day = 24 * 60 * 60 * 1000L
        val now = 1_000 * day
        val phone = setOf("external_primary")
        val known = phone + CARD
        fun cards() = MemoryCards(ApplicationProvider.getApplicationContext())
        assertEquals(emptySet<String>(), cards().away(known, known, now))
        assertEquals(setOf(CARD), cards().away(known, phone, now + 29 * day))
        assertEquals("se dio por perdida", emptySet<String>(), cards().away(known, phone, now + 31 * day))
        // Vuelta a poner, y el reloj del teléfono regresa a su hora: el plazo empieza otra vez.
        assertEquals(emptySet<String>(), cards().away(known, known, now + 40 * day))
        assertEquals(setOf(CARD), cards().away(known, phone, now))
        assertEquals(setOf(CARD), cards().away(known, phone, now + 30 * day))
        assertEquals("una que nunca se había visto", setOf("9999-ffff"), cards().away(setOf("9999-ffff"), phone, now))
    }

    @Test
    fun `before android ten the card comes from the path`() {
        assertEquals("1234-abcd", PhoneStorage.volumeOf("/storage/1234-ABCD/Music/a.mp3"))
        assertEquals("external_primary", PhoneStorage.volumeOf("/storage/emulated/0/Music/1234-ABCD/a.mp3"))
    }

    @Test
    fun `a file seen both ways counts once`() {
        val merged = LocalTrackSync.merge(listOf(entity("1")), listOf(fromFolder("a"), fromFolder("b").copy(sizeBytes = 5)))
        assertEquals(listOf("1", "b"), merged.map { it.sourceId })
    }

    @Test
    fun `excluded folders also exclude subfolders`() {
        val excluded = setOf("Music/Podcasts/")
        assertTrue(LocalTrackSync.isExcluded("Music/Podcasts/", excluded))
        assertTrue(LocalTrackSync.isExcluded("Music/Podcasts/2024/", excluded))
        assertFalse(LocalTrackSync.isExcluded("Music/Rock/", excluded))
        assertFalse(LocalTrackSync.isExcluded(null, excluded))
    }

    @Test
    fun `opus files reported as ogg are recognized by their extension`() {
        // Encontrado en el emulador: "Eres.opus" aparecía como Vorbis.
        assertEquals("audio/opus", LocalTrackSync.refineMimeType("audio/ogg", "02 Eres.opus", null, 128))
        assertEquals("audio/ogg", LocalTrackSync.refineMimeType("audio/ogg", "tema.ogg", null, 128))
        assertEquals("audio/flac", LocalTrackSync.refineMimeType("audio/flac", "a.flac", 24, 1_600))
    }

    @Test
    fun `ALAC reported as mp4 is recognized by its bits and its weight`() {
        // Encontrado en el emulador (26/12): un ALAC de 24 bits salía como AAC, sin su etiqueta de Hi-Res.
        assertEquals("audio/alac", LocalTrackSync.refineMimeType("audio/mp4", "a.m4a", 24, 2_300))
        assertEquals("audio/alac", LocalTrackSync.refineMimeType("audio/mp4", "a.m4a", 16, 800))
        assertEquals("AAC no tiene bits", "audio/mp4", LocalTrackSync.refineMimeType("audio/mp4", "a.m4a", null, 256))
        assertEquals("un AAC no pesa eso", "audio/mp4", LocalTrackSync.refineMimeType("audio/mp4", "a.m4a", 16, 256))
    }

    @Test
    fun `folders are summarized with their song count`() {
        val folders = LocalTrackSync.foldersOf(
            listOf(entity("1", folder = "Music/B/"), entity("2", folder = "Music/A/"), entity("3", folder = "Music/B/")),
        )
        assertEquals(listOf("Music/A/" to 1, "Music/B/" to 2), folders.map { it.path to it.trackCount })
        assertEquals("B", folders[1].name)
    }

    private companion object {
        const val CARD = "1234-abcd"
    }
}
