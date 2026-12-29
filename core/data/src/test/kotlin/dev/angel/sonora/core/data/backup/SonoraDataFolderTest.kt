package dev.angel.sonora.core.data.backup

import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.library.AudioDocument
import dev.angel.sonora.core.data.library.AudioTagReader
import dev.angel.sonora.core.data.library.AudioTags
import dev.angel.sonora.core.data.online.RoomDownloadStore
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.data.quality.MissingFormats
import dev.angel.sonora.core.data.recommendation.RoomTasteStore
import dev.angel.sonora.core.database.cipher.LostLibrary
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.testing.FakeProblemLog
import dev.angel.sonora.core.testing.FakeSettingsRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SonoraDataFolderTest : DatabaseTest() {

    private var settings = FakeSettingsRepository()
    private val problems = FakeProblemLog()

    @Suppress("DEPRECATION")
    private val root: File get() = File(Environment.getExternalStorageDirectory(), "Surco")

    @Suppress("DEPRECATION")
    private val oldRoot: File get() = File(Environment.getExternalStorageDirectory(), "Sonora")

    private var access = true

    /** Lo que dicen de sí mismos los archivos recuperados. */
    private var fileTags = AudioTags()
    private val tagReader = object : AudioTagReader {
        override fun read(document: AudioDocument) = fileTags
    }

    @Before
    fun emptyFolder() {
        root.deleteRecursively()
        oldRoot.deleteRecursively()
    }

    @After
    fun cleanUp() {
        root.deleteRecursively()
        oldRoot.deleteRecursively()
    }

    private fun catalog(): OnlineCatalog {
        val remote = RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO)
        return object : OnlineCatalog {
            override val availableSources: Flow<Set<TrackSource>> = flowOf(emptySet())
            override suspend fun search(query: String) = OnlineSearchResults(query, emptyMap())
            override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> = emptyList()
            override suspend fun save(tracks: List<RemoteTrack>): List<Track> = remote.upsert(tracks)
        }
    }

    private fun TestScope.folder(settings: SettingsRepository = this@SonoraDataFolderTest.settings): SonoraDataFolder {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val backup = FileLibraryBackup(context, library, playlists, catalog(), Dispatchers.IO)
        val downloads = RoomDownloadStore(db.streamingDao(), Dispatchers.IO)
        return SonoraDataFolder(
            context = context,
            backup = backup,
            library = library,
            playlists = playlists,
            settings = settings,
            signals = db.signalDao(),
            taste = RoomTasteStore(db.recommenderDao(), Dispatchers.IO),
            downloads = downloads,
            problems = problems,
            formats = MissingFormats(db.qualityDao(), downloads, tagReader),
            scope = CoroutineScope(backgroundScope.coroutineContext),
            io = Dispatchers.IO,
        ).also { it.accessCheck = { access } }
    }

    private suspend fun play(track: Track, at: Long) = db.signalDao().insertPlayEvent(
        PlayEventEntity(
            trackId = track.id.value,
            startedAt = at,
            listenedMs = 180_000,
            fraction = 0.9f,
            endReason = "ended",
            origin = "list",
            output = "speaker",
        ),
    )

    /** Otra instalación: base vacía, ajustes de fábrica y los mismos archivos de música en el teléfono. */
    private fun reinstall() {
        closeDatabase()
        createDatabase()
        settings = FakeSettingsRepository()
    }

    @Test
    fun `likes, playlists, history and settings survive a reinstall`() = runTest {
        val (luz, marea) = seed(entity("1", title = "Luz de neón", artist = "Faros"), entity("2", title = "Marea alta", artist = "Faros"))
        val glimpse = catalog().save(
            listOf(RemoteTrack(TrackSource.YOUTUBE, "20zVdUxZdwg", "Glimpse of Us", "Joji", durationMs = 234_000)),
        ).single()
        library.setFeedback(luz.id, Feedback.LIKE)
        val list = playlists.create("pato")
        playlists.addTracks(list, listOf(marea.id, glimpse.id), allowDuplicates = true)
        playlists.setSource(list, "https://www.youtube.com/playlist?list=OLAK5uy_pato")
        play(luz, at = 1_000)
        play(glimpse, at = 2_000)
        play(luz, at = 3_000)
        settings.setThemeMode(ThemeMode.LIGHT)
        RoomTasteStore(db.recommenderDao(), Dispatchers.IO).setSeeds(listOf(TasteSeed(TasteSeed.Kind.ARTIST, "Joji")))
        folder().save()

        reinstall()
        seed(entity("7", title = "Luz de neón", artist = "Faros"), entity("8", title = "Marea alta", artist = "Faros"))
        val saved = folder().saved()
        assertNotNull(saved)
        assertEquals(1, saved!!.likes)
        assertEquals(1, saved.playlists)
        assertEquals(3, saved.plays)

        val summary = folder().restore()

        assertEquals(1, summary.likes)
        assertEquals(1, summary.playlists)
        assertEquals(listOf("Luz de neón"), library.observeTracks(TrackFilter.Liked).first().map { it.title })
        val restoredList = playlists.observePlaylists().first().single()
        assertEquals("sigue marcada como de internet", "https://www.youtube.com/playlist?list=OLAK5uy_pato", restoredList.sourceUrl)
        assertEquals(listOf("Marea alta", "Glimpse of Us"), playlists.getEntries(restoredList.id).map { it.track.title })
        val events = db.signalDao().recentPlayEvents(10)
        assertEquals(listOf(3_000L, 2_000L, 1_000L), events.map { it.startedAt })
        assertEquals(ThemeMode.LIGHT, settings.current.value.themeMode)
        assertEquals(listOf(TasteSeed(TasteSeed.Kind.ARTIST, "Joji")), RoomTasteStore(db.recommenderDao(), Dispatchers.IO).seeds())
        assertTrue("no vuelve a preguntar los gustos", settings.current.value.recommendations.onboardingDone)
    }

    @Test
    fun `a restore cut short is still known after closing the app`() = runTest {
        assertFalse(folder().restoring)
        folder().restoring = true
        assertTrue(folder().restoring)
        folder().restoring = false
        assertFalse(folder().restoring)
    }

    @Test
    fun `while the library is lost the empty one is not saved over the good copy`() = runTest {
        settings.setRestoreOffered()
        val folder = folder()
        folder.save()
        val file = File(root, "datos/surco-datos.json")
        file.writeText("la copia buena")
        assertFalse(folder.libraryLost())

        // La base se dañó: la app ya empezó con una vacía, y un Me gusta nuevo pide guardar.
        LostLibrary(ApplicationProvider.getApplicationContext<android.content.Context>()).note()
        assertTrue(folder.libraryLost())
        val reopened = folder()
        reopened.saveQuietly()
        assertEquals("la copia buena", file.readText())

        reopened.forgetLoss()
        assertFalse(reopened.libraryLost())
        reopened.saveQuietly()
        assertTrue("ya decidido, vuelve a guardar", file.readText() != "la copia buena")
    }

    @Test
    fun `history is not duplicated when the app already has plays`() = runTest {
        val (luz) = seed(entity("1"))
        play(luz, at = 1_000)
        folder().save()
        folder().restore()
        assertEquals(1, db.signalDao().playEventCount())
    }

    @Test
    fun `starting from zero renames the data instead of deleting it`() = runTest {
        seed(entity("1")).first().let { library.setFeedback(it.id, Feedback.LIKE) }
        folder().save()
        folder().setAside()
        assertNull(folder().saved())
        val aside = root.listFiles().orEmpty().single { it.name.startsWith("datos-apartados-") }
        assertTrue(File(aside, SonoraDataFolder.DATA_FILE).isFile)
    }

    @Test
    fun `the previous copy is kept once a day and only three are kept`() = runTest {
        seed(entity("1"))
        val previous = File(root, "datos/anteriores").apply { mkdirs() }
        val old = (1..3).map { day ->
            File(previous, "surco-datos-2026010$day-000000.json").apply {
                writeText("{}")
                // La más nueva es de hace un rato: hoy ya hay copia.
                setLastModified(if (day == 3) System.currentTimeMillis() else day * 1_000L)
            }
        }
        folder().save()
        folder().save()
        val copies = previous.listFiles().orEmpty().map { it.name }.sorted()
        assertEquals("la primera vez todavía no hay copia actual", old.map { it.name }, copies)

        old.last().setLastModified(0)
        folder().save()
        val after = previous.listFiles().orEmpty().map { it.name }
        assertEquals(3, after.size)
        assertFalse("se borra la más vieja", old.first().name in after)
    }

    @Test
    fun `with history left out the file keeps likes but no plays`() = runTest {
        val (luz) = seed(entity("1", title = "Luz de neón", artist = "Faros"))
        library.setFeedback(luz.id, Feedback.LIKE)
        play(luz, at = 1_000)
        play(luz, at = 2_000)
        settings.setHistoryInDataFolder(false)
        folder().save()

        val saved = folder().saved()!!
        assertEquals(1, saved.likes)
        assertEquals(0, saved.plays)
        val file = SonoraDataFolder.JSON.decodeFromString(
            UserDataFile.serializer(),
            File(root, "datos/${SonoraDataFolder.DATA_FILE}").readText(),
        )
        assertTrue("ni escuchas ni las canciones del historial", file.history.isEmpty() && file.tracks.isEmpty())

        reinstall()
        seed(entity("7", title = "Luz de neón", artist = "Faros"))
        folder().restore()
        assertEquals(0, db.signalDao().playEventCount())
        assertFalse("la otra instalación tampoco lo guarda", settings.current.value.historyInDataFolder)
    }

    @Test
    fun `with history on (the default) plays are still saved`() = runTest {
        val (luz) = seed(entity("1"))
        play(luz, at = 1_000)
        assertTrue(settings.current.value.historyInDataFolder)
        folder().save()
        assertEquals(1, folder().saved()?.plays)
    }

    @Test
    fun `the folder says its real name without touching the disk`() = runTest {
        // Las pruebas corren con el paquete de la app normal: "Surco" (la experimental dice "Surco Exp").
        assertEquals("Surco", folder().folderName)
        assertFalse("solo preguntar el nombre no crea la carpeta", root.exists())
    }

    @Test
    fun `clearing the previous copies deletes only those`() = runTest {
        val previous = File(root, "datos/anteriores").apply { mkdirs() }
        File(previous, "surco-datos-20260101-000000.json").writeText("{}")
        File(previous, "sonora-datos-20250101-000000.json").writeText("{}")
        File(previous, "nota.txt").writeText("de otra app")
        folder().clearPrevious()
        assertEquals(listOf("nota.txt"), previous.listFiles().orEmpty().map { it.name })
    }

    @Test
    fun `an old backup file (version 1) is read as saved data`() = runTest {
        File(root, "datos").mkdirs()
        File(root, "datos/${SonoraDataFolder.DATA_FILE}").writeText(
            """{"likes":[{"source":"youtube","id":"20zVdUxZdwg","title":"Glimpse of Us","artist":"Joji"}],"playlists":[]}""",
        )
        assertEquals(1, folder().saved()?.likes)
        assertEquals(1, folder().restore().likes)
    }

    @Test
    fun `the old Sonora folder with only data becomes Surco`() = runTest {
        File(oldRoot, "datos").mkdirs()
        File(oldRoot, "datos/${SonoraDataFolder.OLD_DATA_FILE}").writeText(
            """{"likes":[{"source":"youtube","id":"20zVdUxZdwg","title":"Glimpse of Us","artist":"Joji"}],"playlists":[]}""",
        )
        assertEquals(1, folder().saved()?.likes)
        assertFalse(oldRoot.exists())
        assertTrue(File(root, "datos/${SonoraDataFolder.DATA_FILE}").isFile)
    }

    @Test
    fun `the old Sonora folder with downloads stays where it is`() = runTest {
        File(oldRoot, "datos").mkdirs()
        File(oldRoot, "datos/${SonoraDataFolder.OLD_DATA_FILE}").writeText("""{"likes":[],"playlists":[]}""")
        File(oldRoot, "Descargas").mkdirs()
        File(oldRoot, "Descargas/youtube-abc.m4a").writeText("audio")
        settings.setDownloadsInSonoraFolder(true)
        val folder = folder()
        assertNotNull(folder.saved())
        assertFalse(root.exists())
        assertEquals(oldRoot.canonicalPath, folder.downloadsDirectory()?.canonicalPath)
        assertTrue(folder.isInDownloads(File(oldRoot, "Descargas/youtube_abc.m4a")))
    }

    @Test
    fun `a damaged file counts as no saved data`() = runTest {
        File(root, "datos").mkdirs()
        File(root, "datos/${SonoraDataFolder.DATA_FILE}").writeText("{ esto no es json")
        assertNull(folder().saved())
    }

    /** Ajustes que a veces no se pueden leer (el Keystore o la base que no responden no son un error de disco). */
    private class Unreadable(private val real: FakeSettingsRepository) : SettingsRepository by real {
        var broken = false
        override val settings: Flow<AppSettings> = flow {
            check(!broken) { "sin respuesta" }
            emitAll(real.settings)
        }
    }

    @Test
    fun `a change is still pending when saving fails for any reason`() = runTest {
        seed(entity("1"))
        val unreadable = Unreadable(settings)
        val folder = folder(unreadable)
        folder.save()
        assertFalse("sin cambios no se vuelve a guardar", folder.saveIfChanged())

        unreadable.broken = true
        assertTrue(runCatching { folder.save() }.exceptionOrNull() is IllegalStateException)
        unreadable.broken = false
        assertTrue(folder.saveIfChanged())
    }

    @Test
    fun `the automatic save survives an unexpected error and leaves it noted`() = runTest {
        settings.setRestoreOffered()
        val unreadable = Unreadable(settings).apply { broken = true }
        folder(unreadable).saveSoon()
        runCurrent()
        assertEquals(listOf(ErrorCode.DATA_SAVE), problems.recorded.map { it.what })
    }

    @Test
    fun `without access nothing is read or written`() = runTest {
        access = false
        seed(entity("1"))
        folder().save()
        assertFalse(File(root, "datos").exists())
        assertNull(folder().saved())
        assertNull(folder().downloadsDirectory())
    }

    @Test
    fun `downloads go to the folder unless it was turned off or they are encrypted`() = runTest {
        val folder = folder()
        settings.setDownloadsInSonoraFolder(false)
        assertNull(folder.downloadsDirectory())
        settings.current.value = AppSettings(streaming = StreamingSettings(encryptDownloads = true))
        assertNull(folder.downloadsDirectory())
        settings.current.value = AppSettings()
        val downloads = folder.downloadsDirectory()
        assertEquals(root.canonicalPath, downloads?.canonicalPath)
        assertTrue(folder.isInDownloads(File(downloads, "youtube_x.m4a")))
        assertFalse(folder.isInDownloads(File(root, "datos/surco-datos.json")))
    }

    @Test
    fun `songs already in Sonora Descargas count as downloaded after a reinstall`() = runTest {
        val glimpse = catalog().save(
            listOf(RemoteTrack(TrackSource.YOUTUBE, "20zVdUxZdwg", "Glimpse of Us", "Joji", durationMs = 234_000)),
        ).single()
        library.setFeedback(glimpse.id, Feedback.LIKE)
        folder().save()
        File(root, "Descargas").mkdirs()
        val song = File(root, "Descargas/youtube_20zVdUxZdwg.m4a").apply { writeBytes(ByteArray(4_000)) }
        val lossless = catalog().save(
            listOf(RemoteTrack(TrackSource.JAMENDO, "77", "Marea", "Faros", durationMs = 200_000)),
        ).single()
        playlists.addTracks(playlists.create("Mía"), listOf(lossless.id), allowDuplicates = true)
        folder().save()
        File(root, "Descargas/jamendo_77.flac").writeBytes(ByteArray(4_000))
        fileTags = AudioTags(durationMs = 200_000, sampleRateHz = 96_000, bitDepth = 24)

        reinstall()
        folder().restore()
        library.observeTracks(TrackFilter.HiRes).first { songs -> songs.any { it.title == "Marea" } }

        val liked = library.observeTracks(TrackFilter.Liked).first().single()
        val file = RoomDownloadStore(db.streamingDao(), Dispatchers.IO).file(liked.id)
        assertEquals(song.absolutePath, file?.path)
        assertEquals("audio/mp4", file?.mimeType)

        File(root, "Descargas/nota.txt").writeText("del usuario")
        folder().gatherDownloads()
        val moved = File(root, song.name)
        assertEquals(moved.absolutePath, RoomDownloadStore(db.streamingDao(), Dispatchers.IO).file(liked.id)?.path)
        assertTrue(moved.isFile)
        assertFalse(song.exists())
        assertTrue("lo que no es una descarga no se toca", File(root, "Descargas/nota.txt").isFile)
    }

    /** Con ".webm" la galería del teléfono las enseñaba como videos en negro. */
    @Test
    fun `songs saved with a video name get a music one, and the phone is told`() = runTest {
        val song = catalog().save(
            listOf(RemoteTrack(TrackSource.YOUTUBE, "20zVdUxZdwg", "Glimpse of Us", "Joji", durationMs = 234_000)),
        ).single()
        root.mkdirs()
        val old = File(root, "youtube_20zVdUxZdwg.webm").apply { writeBytes(ByteArray(4_000)) }
        val mine = File(root, "mi video.webm").apply { writeBytes(ByteArray(10)) }
        val downloads = RoomDownloadStore(db.streamingDao(), Dispatchers.IO)
        downloads.markQueued(listOf(song.id))
        downloads.markDone(song.id, DownloadedFile(old.absolutePath, "audio/webm; codecs=\"opus\"", 4_000, 132, 48_000, null))
        val told = mutableListOf<String>()
        val folder = folder().also { it.tellPhone = { paths -> told += paths } }

        folder.gatherDownloads()

        val renamed = File(root, "youtube_20zVdUxZdwg.mka")
        val file = downloads.file(song.id)
        assertEquals(renamed.absolutePath, file?.path)
        assertEquals("audio/webm; codecs=\"opus\"", file?.mimeType)
        assertEquals(4_000, renamed.length())
        assertFalse(old.exists())
        assertTrue(folder.isInDownloads(renamed))
        assertTrue("un video del usuario no se toca", mine.isFile)
        assertEquals(listOf(old.path, renamed.path), told)

        told.clear()
        folder.gatherDownloads()
        assertEquals("ya está: no se vuelve a avisar", emptyList<String>(), told)
    }

    private fun savedAt(): Long = SonoraDataFolder.JSON.decodeFromString(
        UserDataFile.serializer(),
        File(root, "datos/${SonoraDataFolder.DATA_FILE}").readText(),
    ).savedAt

    /** Para que dos guardados seguidos no caigan en el mismo milisegundo. */
    private fun tick() = Thread.sleep(5)

    @Test
    fun `without changes a second save does not rewrite the file`() = runTest {
        seed(entity("1"))
        val folder = folder()
        folder.save()
        val first = savedAt()
        tick()
        assertFalse(folder.saveIfChanged())
        assertEquals(first, savedAt())
    }

    @Test
    fun `a new play makes the next save rewrite the file`() = runTest {
        val (song) = seed(entity("1"))
        val folder = folder()
        folder.save()
        val first = savedAt()
        tick()
        play(song, at = 5_000)
        assertTrue(folder.saveIfChanged())
        assertTrue(savedAt() > first)
    }

    @Test
    fun `with history left out a new play does not rewrite the file`() = runTest {
        val (song) = seed(entity("1"))
        settings.setHistoryInDataFolder(false)
        val folder = folder()
        folder.save()
        play(song, at = 5_000)
        assertFalse(folder.saveIfChanged())
    }

    @Test
    fun `a new like triggers a save even without new plays`() = runTest {
        val (song) = seed(entity("1"))
        val folder = folder()
        folder.startAutoSave()
        testScheduler.runCurrent()
        folder.save()
        assertFalse(folder.saveIfChanged())
        library.setFeedback(song.id, Feedback.LIKE)
        // La base avisa del cambio desde otro hilo: se espera a que el guardado automático lo note.
        val deadline = System.currentTimeMillis() + 3_000
        var saved = false
        while (!saved && System.currentTimeMillis() < deadline) {
            testScheduler.runCurrent()
            saved = folder.saveIfChanged()
            if (!saved) Thread.sleep(50)
        }
        assertTrue(saved)
    }

    @Test
    fun `save now always writes`() = runTest {
        seed(entity("1"))
        val folder = folder()
        folder.save()
        val first = savedAt()
        tick()
        folder.save()
        assertTrue(savedAt() > first)
    }
}
