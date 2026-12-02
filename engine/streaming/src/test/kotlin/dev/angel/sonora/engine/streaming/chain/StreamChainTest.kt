package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityProfile
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.core.domain.streaming.StartupResolution
import dev.angel.sonora.core.testing.FakeDeviceIntegrity
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeProviderHealthStore
import dev.angel.sonora.core.testing.FakeRemoteTrackRepository
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeStartupLog
import dev.angel.sonora.engine.streaming.net.HttpStatusException
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamChainTest {

    private var now = 1_000_000L
    private val clock = Clock { now }
    private val config = ResilienceConfig()
    private val integrity = FakeDeviceIntegrity()
    private val settings = FakeSettingsRepository().apply {
        current.value = AppSettings(
            streaming = StreamingSettings(ytDlpUrl = "https://pc.example"),
        )
    }
    private val remoteTracks = FakeRemoteTrackRepository()
    private val downloads = FakeDownloadStore()
    private val library = FakeLibraryRepository()
    private val healthStore = FakeProviderHealthStore()
    private val health = ProviderHealth(healthStore, config, clock)
    private val network = FakeNetworkStatus()
    private val startup = FakeStartupLog()

    private val newPipe = FakeProvider(ProviderId.NEWPIPE)
    private val ytDlp = FakeProvider(ProviderId.YTDLP)
    private val piped = FakeProvider(ProviderId.INNERTUBE)
    private val audius = FakeProvider(ProviderId.AUDIUS)

    /** Planes cuya dirección de audio "YouTube" rechaza al comprobarla. */
    private val rejected = mutableSetOf<ProviderId>()
    private val probed = mutableListOf<ProviderId>()
    private val probe = StreamProbe { candidate ->
        probed += candidate.provider
        if (candidate.provider in rejected) throw HttpStatusException(403, "rechazada")
    }

    private var flac: StreamCandidate? = null
    private var flacDownloadable = false
    private val flacCopy =
        StreamCandidate(ProviderId.JAMENDO, "https://prod-1.storage.jamendo.com/?format=flac", "audio/flac", bitDepth = 16)

    private val song = RemoteTrack(TrackSource.YOUTUBE, "dQw4w9WgXcQ", "Luz de neón", "Faros", durationMs = 200_000)

    private fun TestScope.chain(
        policy: SourcePolicySource = OpenSourcePolicy,
        tracks: RemoteTrackRepository = remoteTracks,
        store: DownloadStore = downloads,
    ) = StreamChain(
        providers = setOf(newPipe, ytDlp, piped, audius),
        settings = CurrentSettings(settings, integrity),
        remoteTracks = tracks,
        downloads = store,
        library = library,
        health = health,
        config = config,
        clock = clock,
        network = network,
        policy = policy,
        scope = backgroundScope,
        probe = probe,
        startup = startup,
        lossless = { _, toDownload -> flac.takeIf { !toDownload || flacDownloadable } },
    )

    private suspend fun saveSong() = remoteTracks.upsert(listOf(song)).single()

    @Test
    fun `an address of plan B that youtube rejects is a failure and plan C answers`() = runTest {
        saveSong()
        newPipe.fail = true
        rejected += ProviderId.YTDLP
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.INNERTUBE, resolved.candidate.provider)
        assertEquals("HTTP 403", healthStore.events.value.last { it.provider == ProviderId.YTDLP }.error)
        // El A no se comprueba: sus direcciones se piden con POST y un GET normal las rechazaría.
        assertEquals(listOf(ProviderId.YTDLP, ProviderId.INNERTUBE), probed)
    }

    @Test
    fun `plan A failing falls through to plan B and records the failure`() = runTest {
        saveSong()
        newPipe.fail = true
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.YTDLP, resolved.candidate.provider)
        assertFalse(healthStore.events.value.first { it.provider == ProviderId.NEWPIPE }.success)
        assertTrue(healthStore.events.value.first { it.provider == ProviderId.YTDLP }.success)
    }

    @Test
    fun `without an own service, volunteer servers still answer right after plan A`() = runTest {
        saveSong()
        settings.current.value = AppSettings(streaming = StreamingSettings())
        newPipe.fail = true
        assertEquals(ProviderId.YTDLP, chain().resolve(song.source, song.sourceId).candidate.provider)
    }

    @Test
    fun `a provider retired by the signed policy is skipped and the next plan answers`() = runTest {
        saveSong()
        val policy = object : SourcePolicySource {
            override val current = SourcePolicy(blockedProviders = setOf(ProviderId.NEWPIPE))
            override suspend fun refreshIfStale() = Unit
        }
        assertEquals(ProviderId.YTDLP, chain(policy).resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(0, newPipe.calls)
    }

    @Test
    fun `a cold provider gets the cold-start margin, a warm one only 3 seconds`() = runTest {
        saveSong()
        val chain = chain()
        // En frío: 5 s caben en los 10 s de arranque.
        newPipe.delayMs = 5_000
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)

        // Ya caliente: los mismos 5 s superan los 3 s y entra el siguiente plan.
        val resolved = chain.resolveCandidates(song)
        assertEquals(ProviderId.YTDLP, resolved.first().provider)
        assertEquals("Tiempo agotado", healthStore.events.value.last { it.provider == ProviderId.NEWPIPE }.error)
    }

    @Test
    fun `a plan that takes a couple of seconds is waited for instead of racing the backups against it`() = runTest {
        saveSong()
        // NewPipe tarda 2 s (descifrar el reproductor en el teléfono): se espera, como en la 1.8.6. Con la carrera de
        // la 1.9.0 ganaba yt-dlp, y sus URLs YouTube las rechaza al pedirlas desde el teléfono.
        newPipe.delayMs = 2_000
        val chain = chain()
        chain.resolveCandidates(song)
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
        assertEquals(0, ytDlp.calls + piped.calls)
    }

    @Test
    fun `downloads give each plan the background margin`() = runTest {
        saveSong()
        newPipe.delayMs = 15_000
        assertEquals(ProviderId.NEWPIPE, chain().resolveCandidates(song, background = true).first().provider)
    }

    @Test
    fun `three failures open the circuit, then a single trial after the cooldown`() = runTest {
        saveSong()
        val chain = chain()
        // Todos fallan, así NewPipe se intenta en cada vuelta hasta abrir su interruptor.
        listOf(newPipe, ytDlp, piped).forEach { it.fail = true }
        repeat(config.failuresToOpenCircuit) {
            runCatching { chain.resolveCandidates(song) }
        }
        val callsWhenOpened = newPipe.calls
        runCatching { chain.resolveCandidates(song) }
        assertEquals("abierto: no se le pide nada", callsWhenOpened, newPipe.calls)

        now += config.circuitCooldown.inWholeMilliseconds
        newPipe.fail = false
        val candidates = chain.resolveCandidates(song)
        assertEquals(callsWhenOpened + 1, newPipe.calls)
        assertEquals(ProviderId.NEWPIPE, candidates.first().provider)
    }

    @Test
    fun `after a plan runs out of time the next song gives it the long margin`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolveCandidates(song)
        // Red lenta: 5 s no caben en los 3 s y responde el siguiente plan...
        newPipe.delayMs = 5_000
        assertEquals(ProviderId.YTDLP, chain.resolveCandidates(song).first().provider)
        // ...pero la próxima vez se le espera con el margen largo y vuelve a responder NewPipe.
        ytDlp.fail = true
        piped.fail = true
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `a slow network blocks a plan only briefly, not for 15 minutes`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolveCandidates(song)
        // Todos fallan (NewPipe por tiempo), así NewPipe se intenta en cada vuelta hasta abrir su interruptor.
        newPipe.delayMs = 60_000
        ytDlp.fail = true
        piped.fail = true
        repeat(config.failuresToOpenCircuit) { runCatching { chain.resolveCandidates(song) } }
        val callsWhenOpened = newPipe.calls
        runCatching { chain.resolveCandidates(song) }
        assertEquals("abierto: no se le pide nada", callsWhenOpened, newPipe.calls)

        // Con la red de vuelta se le pregunta a los 30 s, no a los 15 min.
        now += config.networkCooldown.inWholeMilliseconds
        newPipe.delayMs = 0
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `the provider with the best recent history goes first`() = runTest {
        saveSong()
        val chain = chain()
        // NewPipe falla dos veces (sin abrir el interruptor) mientras yt-dlp responde.
        newPipe.fail = true
        repeat(2) { chain.resolveCandidates(song) }
        newPipe.fail = false
        val before = newPipe.calls
        val candidates = chain.resolveCandidates(song)

        assertEquals(ProviderId.YTDLP, candidates.first().provider)
        assertEquals("NewPipe ya no es el primero", before, newPipe.calls)
    }

    @Test
    fun `plan D finds the same song in another catalog`() = runTest {
        saveSong()
        newPipe.fail = true
        ytDlp.fail = true
        piped.fail = true
        audius.searchResults = listOf(
            RemoteTrack(TrackSource.AUDIUS, "x1", "Otra canción", "Faros", durationMs = 200_000),
            RemoteTrack(TrackSource.AUDIUS, "x2", "Luz de Neon (Official Audio)", "Faros", durationMs = 201_500),
        )
        val candidates = chain().resolveCandidates(song)

        assertEquals(ProviderId.AUDIUS, candidates.first().provider)
        assertEquals("https://audius.example/x2", candidates.first().url)
        assertTrue(healthStore.events.value.any { it.provider == ProviderId.FALLBACK && it.success })
    }

    @Test
    fun `plan D rejects a match whose duration is too different`() = runTest {
        saveSong()
        listOf(newPipe, ytDlp, piped).forEach { it.fail = true }
        audius.searchResults = listOf(RemoteTrack(TrackSource.AUDIUS, "x2", "Luz de neón", "Faros", durationMs = 260_000))
        try {
            chain().resolveCandidates(song)
            fail("Debió fallar: ninguna fuente tiene la misma canción")
        } catch (_: NoStreamException) {
            assertTrue(healthStore.events.value.any { it.provider == ProviderId.FALLBACK && !it.success })
        }
    }

    @Test
    fun `a downloaded file is used before any provider`() = runTest {
        val track = saveSong()
        val file = File.createTempFile("sonora", ".webm").apply { deleteOnExit() }
        downloads.files[track.id] = DownloadedFile(file.absolutePath, "audio/webm", file.length(), 160, 48_000, null)

        val resolved = chain().resolve(song.source, song.sourceId)

        assertTrue(resolved.isOffline)
        assertTrue(resolved.candidate.url.startsWith("file:"))
        assertEquals(0, newPipe.calls + ytDlp.calls + piped.calls)
    }

    @Test
    fun `resolved URLs are reused until close to expiry and dropped after a playback failure`() = runTest {
        saveSong()
        val chain = chain()
        newPipe.expiresInMs = 30.minutes.inWholeMilliseconds

        chain.resolve(song.source, song.sourceId)
        chain.resolve(song.source, song.sourceId)
        assertEquals(1, newPipe.calls)

        // A menos de 5 min de caducar se renueva.
        now += 26.minutes.inWholeMilliseconds
        chain.resolve(song.source, song.sourceId)
        assertEquals(2, newPipe.calls)

        // Tras un fallo al reproducir, la URL se descarta y el reintento va a otro plan (abajo, más detalle).
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.YTDLP, chain.resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(2, newPipe.calls)
    }

    @Test
    fun `after its audio is rejected while playing, the same plan is not asked again for that song`() = runTest {
        saveSong()
        val chain = chain()
        assertEquals(ProviderId.NEWPIPE, chain.resolve(song.source, song.sourceId).candidate.provider)

        // YouTube contestó 403 a la URL de NewPipe: el reintento no vuelve a NewPipe (daría otra URL igual).
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.YTDLP, chain.resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(1, newPipe.calls)

        // Si el de respaldo también falla, sigue el siguiente plan.
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.INNERTUBE, chain.resolve(song.source, song.sourceId).candidate.provider)

        // Pasada la media hora, NewPipe vuelve a probarse con la primera.
        now += 31.minutes.inWholeMilliseconds
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.NEWPIPE, chain.resolve(song.source, song.sourceId).candidate.provider)
    }

    @Test
    fun `when every plan of the source was rejected, the same song is looked up in another catalog`() = runTest {
        saveSong()
        val chain = chain()
        audius.searchResults = listOf(RemoteTrack(TrackSource.AUDIUS, "a1", song.title, song.artist, durationMs = song.durationMs))
        listOf(ProviderId.NEWPIPE, ProviderId.YTDLP, ProviderId.INNERTUBE).forEach { expected ->
            assertEquals(expected, chain.resolve(song.source, song.sourceId).candidate.provider)
            chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        }
        assertEquals(ProviderId.AUDIUS, chain.resolve(song.source, song.sourceId).candidate.provider)
    }

    @Test
    fun `without network nothing is tried and no provider is blamed`() = runTest {
        saveSong()
        network.canStream.value = false
        try {
            chain().resolve(song.source, song.sourceId)
            fail("Sin red no debe resolver")
        } catch (_: OfflineException) {
            assertEquals(0, newPipe.calls + ytDlp.calls + piped.calls + audius.calls)
            assertTrue(healthStore.events.value.isEmpty())
        }
    }

    @Test
    fun `downloads still play without network`() = runTest {
        val track = saveSong()
        val file = File.createTempFile("sonora", ".webm").apply { deleteOnExit() }
        downloads.files[track.id] = DownloadedFile(file.absolutePath, "audio/webm", file.length(), 160, 48_000, null)
        network.canStream.value = false

        assertTrue(chain().resolve(song.source, song.sourceId).isOffline)
    }

    @Test
    fun `a provider that returns a URL outside its domains is treated as failed`() = runTest {
        saveSong()
        newPipe.urlOverride = "https://evil.example/audio.webm"
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.YTDLP, resolved.candidate.provider)
        assertEquals("URL no permitida", healthStore.events.value.first { it.provider == ProviderId.NEWPIPE }.error)
    }

    @Test
    fun `turned off providers are skipped`() = runTest {
        saveSong()
        settings.updateStreaming { it.copy(newPipeEnabled = false) }
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.YTDLP, resolved.candidate.provider)
        assertEquals(0, newPipe.calls)
    }

    @Test
    fun `the first resolution is reported as a cold start and the next one comes from the cache`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolve(song.source, song.sourceId)
        chain.resolve(song.source, song.sourceId)

        val (first, second) = startup.resolutions
        assertEquals((song.source to song.sourceId) to StartupResolution(ProviderId.NEWPIPE, 0, fromCache = false, cold = true), first)
        assertEquals((song.source to song.sourceId) to StartupResolution(ProviderId.NEWPIPE, 0, fromCache = true, cold = false), second)
        assertEquals(1, newPipe.calls)
    }

    @Test
    fun `a song resolved by a plan that was already warm is not a cold start`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolve(song.source, song.sourceId)
        chain.resolve(TrackSource.YOUTUBE, "otra")

        assertEquals(listOf(true, false), startup.resolutions.map { it.second.cold })
        assertEquals(listOf(false, false), startup.resolutions.map { it.second.fromCache })
    }

    @Test
    fun `a ready address is served without looking at the database again`() = runTest {
        val gets = countingTracks()
        saveSong()
        val chain = chain(tracks = gets)
        chain.resolve(song.source, song.sourceId)
        // La primera canción empieza a vigilar las descargas; aquí llega la lista (vacía).
        runCurrent()
        val afterFirst = gets.calls

        val again = chain.resolve(song.source, song.sourceId)
        assertEquals(ProviderId.NEWPIPE, again.candidate.provider)
        assertEquals("la segunda vez no consulta la base", afterFirst, gets.calls)
        assertEquals(listOf(false, true), startup.resolutions.map { it.second.fromCache })
    }

    @Test
    fun `a song with a download still goes the long way so the file wins over the address`() = runTest {
        val track = saveSong()
        val chain = chain()
        chain.resolve(song.source, song.sourceId)
        runCurrent()
        // Se descargó después de tener la dirección.
        val file = File.createTempFile("sonora", ".webm").apply { deleteOnExit() }
        downloads.files[track.id] = DownloadedFile(file.absolutePath, "audio/webm", file.length(), 160, 48_000, null)
        downloads.all.value = listOf(Download(track, DownloadState.DONE, file.length(), file.length(), ProviderId.NEWPIPE, 0L))
        runCurrent()

        assertTrue(chain.resolve(song.source, song.sourceId).isOffline)
    }

    @Test
    fun `a download that is only queued or failed does not stop the shortcut`() = runTest {
        val gets = countingTracks()
        val track = saveSong()
        val chain = chain(tracks = gets)
        chain.resolve(song.source, song.sourceId)
        downloads.all.value = listOf(
            Download(track, DownloadState.QUEUED, 0L, null, null, 0L),
            Download(track.copy(uri = "sonora://youtube/otra"), DownloadState.FAILED, 0L, null, null, 0L),
        )
        runCurrent()
        val afterFirst = gets.calls

        chain.resolve(song.source, song.sourceId)
        assertEquals("sin archivo, la dirección guardada sirve igual", afterFirst, gets.calls)
    }

    @Test
    fun `before the download list is known there is no shortcut`() = runTest {
        val gets = countingTracks()
        saveSong()
        // La lista de descargas nunca llega (la base aún no contestó).
        val silent = object : DownloadStore by downloads {
            override fun observeAll(): Flow<List<Download>> = flow { awaitCancellation() }
        }
        val chain = chain(tracks = gets, store = silent)
        chain.resolve(song.source, song.sourceId)
        runCurrent()
        val afterFirst = gets.calls
        chain.resolve(song.source, song.sourceId)
        assertEquals(afterFirst + 1, gets.calls)
    }

    /** Las canciones guardadas, contando cuántas veces se consultan. */
    private fun countingTracks() = object : RemoteTrackRepository by remoteTracks {
        var calls = 0

        override suspend fun get(source: TrackSource, sourceId: String): Track? {
            calls++
            return remoteTracks.get(source, sourceId)
        }
    }

    @Test
    fun `a downloaded song is not reported because no plan was asked`() = runTest {
        val track = saveSong()
        val file = File.createTempFile("sonora", ".webm").apply { deleteOnExit() }
        downloads.files[track.id] = DownloadedFile(file.absolutePath, "audio/webm", file.length(), 160, 48_000, null)
        chain().resolve(song.source, song.sourceId)

        assertTrue(startup.resolutions.isEmpty())
    }

    @Test
    fun `preparing runs once per plan no matter how many times it is asked`() = runTest {
        val chain = chain()
        chain.prepare()
        chain.prepare()

        assertEquals(1, newPipe.prepareCalls)
        assertEquals(1, ytDlp.prepareCalls)
        assertEquals(0, newPipe.calls)
    }

    @Test
    fun `a failed preparation does not touch the score and the first song still gets the cold margin`() = runTest {
        saveSong()
        newPipe.prepareFails = true
        val chain = chain()
        chain.prepare()

        assertTrue(healthStore.events.value.isEmpty())
        assertEquals(health.score(ProviderId.YTDLP), health.score(ProviderId.NEWPIPE), 0.0)
        // Sigue en frío: 5 s caben en los 10 s de arranque y no entra otro plan.
        newPipe.delayMs = 5_000
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `preparing does not shorten the limit of the first song`() = runTest {
        saveSong()
        val chain = chain()
        chain.prepare()

        // Preparar adelanta solo una parte: 5 s siguen cabiendo en los 10 s de arranque y no entra un plan de respaldo.
        newPipe.delayMs = 5_000
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
        assertTrue(healthStore.events.value.none { it.error == "Tiempo agotado" })
    }

    @Test
    fun `nothing is prepared without network or for plans that are turned off`() = runTest {
        network.canStream.value = false
        val chain = chain()
        chain.prepare()
        assertEquals(0, newPipe.prepareCalls)

        network.canStream.value = true
        settings.current.value = AppSettings(streaming = StreamingSettings(newPipeEnabled = false))
        chain.prepare()
        assertEquals(0, newPipe.prepareCalls)
        assertTrue(healthStore.events.value.isEmpty())
    }

    @Test
    fun `a song that has not started is upgraded to FLAC, one already opened keeps its file`() = runTest {
        saveSong()
        flac = flacCopy
        val item = song.source to song.sourceId
        val chain = chain()
        assertTrue(chain.upgrade(listOf(item)).isEmpty()) // aún sin dirección

        chain.prefetch(listOf(item))
        assertEquals(listOf(item), chain.upgrade(listOf(item)))
        assertEquals("audio/flac", chain.open(song.source, song.sourceId).candidate.mimeType)

        val other = chain()
        other.prefetch(listOf(item))
        other.open(song.source, song.sourceId)
        assertTrue(other.upgrade(listOf(item)).isEmpty())
        assertEquals(ProviderId.NEWPIPE, other.open(song.source, song.sourceId).candidate.provider)
    }

    @Test
    fun `a FLAC that fails while playing goes back to the normal plan`() = runTest {
        saveSong()
        flac = flacCopy
        val item = song.source to song.sourceId
        val chain = chain()
        chain.prefetch(listOf(item))
        chain.upgrade(listOf(item))
        chain.open(song.source, song.sourceId)
        chain.reportPlaybackFailure(song.source, song.sourceId, "404")
        assertEquals(ProviderId.NEWPIPE, chain.open(song.source, song.sourceId).candidate.provider)
        assertTrue(chain.upgrade(listOf(item)).isEmpty())
    }

    @Test
    fun `mobile data and the light profiles never look for FLAC`() = runTest {
        saveSong()
        flac = flacCopy
        val item = song.source to song.sourceId
        val chain = chain()
        chain.prefetch(listOf(item))
        network.isMetered.value = true
        assertTrue(chain.upgrade(listOf(item)).isEmpty())
        network.isMetered.value = false
        settings.current.value = AppSettings(streaming = StreamingSettings(streamQuality = QualityProfile.SAVER))
        assertTrue(chain.upgrade(listOf(item)).isEmpty())
    }

    @Test
    fun `downloads take the FLAC only when it may be saved`() = runTest {
        saveSong()
        flac = flacCopy
        assertEquals(ProviderId.NEWPIPE, chain().resolveCandidates(song, background = true).first().provider)
        flacDownloadable = true
        assertEquals(ProviderId.JAMENDO, chain().resolveCandidates(song, background = true).first().provider)
        assertEquals(ProviderId.NEWPIPE, chain().resolveCandidates(song).first().provider)
    }

    private inner class FakeProvider(override val id: ProviderId) : SourceProvider {
        var fail = false
        var delayMs = 0L
        var calls = 0
        var expiresInMs: Long? = null
        var searchResults: List<RemoteTrack> = emptyList()
        var urlOverride: String? = null

        var prepareFails = false
        var prepareCalls = 0

        override suspend fun prepare() {
            prepareCalls++
            if (prepareFails) throw IOException("sin red")
        }

        override fun isEnabled(settings: StreamingSettings) = when (id) {
            ProviderId.NEWPIPE -> settings.youtubeEnabled && settings.newPipeEnabled
            ProviderId.AUDIUS -> settings.audiusEnabled
            else -> settings.youtubeEnabled
        }

        override suspend fun search(query: String, limit: Int): List<RemoteTrack> = searchResults

        override suspend fun trending(genre: ExploreGenre?, limit: Int): List<RemoteTrack> = emptyList()

        override suspend fun resolve(track: RemoteTrack): List<StreamCandidate> {
            calls++
            if (delayMs > 0) delay(delayMs)
            if (fail) throw IOException("falla simulada")
            return listOf(
                StreamCandidate(
                    provider = id,
                    url = urlOverride ?: if (id.source == TrackSource.YOUTUBE) {
                        "https://rr1---sn-${id.key}.googlevideo.com/videoplayback?id=${track.sourceId}"
                    } else {
                        "https://${id.key}.example/${track.sourceId}"
                    },
                    mimeType = "audio/webm; codecs=\"opus\"",
                    bitrateKbps = 160,
                    expiresAtMs = expiresInMs?.let { now + it },
                ),
            )
        }
    }
}
