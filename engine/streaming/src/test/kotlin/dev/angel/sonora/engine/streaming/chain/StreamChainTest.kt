package dev.angel.sonora.engine.streaming.chain

import dev.angel.sonora.core.domain.config.ResilienceConfig
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.ProviderId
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
import kotlinx.coroutines.test.currentTime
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
    )

    private suspend fun saveSong() = remoteTracks.upsert(listOf(song)).single()

    @Test
    fun `an address of plan C that youtube rejects is a failure and plan B answers`() = runTest {
        saveSong()
        newPipe.fail = true
        rejected += ProviderId.INNERTUBE
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.YTDLP, resolved.candidate.provider)
        assertEquals("HTTP 403", healthStore.events.value.last { it.provider == ProviderId.INNERTUBE }.error)
        // El A no se comprueba: sus direcciones se piden con POST y un GET normal las rechazaría.
        assertEquals(listOf(ProviderId.INNERTUBE, ProviderId.YTDLP), probed)
    }

    @Test
    fun `switching between mobile data and wifi asks for the address again`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolve(song.source, song.sourceId)
        chain.resolve(song.source, song.sourceId)
        runCurrent()
        assertEquals("La segunda sale de la caché", 1, newPipe.calls)

        // YouTube ata la dirección a la conexión: pedida con datos y usada en Wi-Fi, responde 403.
        network.network.value = 2L
        runCurrent()
        chain.resolve(song.source, song.sourceId)
        assertEquals(2, newPipe.calls)
    }

    @Test
    fun `a plan whose addresses youtube rejects on two songs goes last until the network changes`() = runTest {
        val other = RemoteTrack(TrackSource.YOUTUBE, "kArmejTFEuo", "Queso azul", "Lila", durationMs = 180_000)
        val third = RemoteTrack(TrackSource.YOUTUBE, "J7p4bzqLvCw", "Luces", "Semana", durationMs = 200_000)
        remoteTracks.upsert(listOf(song, other, third))
        val chain = chain()
        runCurrent()
        // Una sola canción rechazada no basta: puede ser cosa de esa canción.
        assertEquals(ProviderId.NEWPIPE, chain.resolve(song.source, song.sourceId).candidate.provider)
        chain.reportPlaybackFailure(song.source, song.sourceId, "ERROR_CODE_IO_BAD_HTTP_STATUS")
        assertEquals(ProviderId.NEWPIPE, chain.resolve(other.source, other.sourceId).candidate.provider)

        // La segunda canción distinta rechazada (registro del 19/12: 403 en todas): NewPipe pasa al final.
        chain.reportPlaybackFailure(other.source, other.sourceId, "ERROR_CODE_IO_BAD_HTTP_STATUS")
        assertEquals(ProviderId.INNERTUBE, chain.resolve(third.source, third.sourceId).candidate.provider)

        // En otra red se le vuelve a dar el primer lugar.
        network.network.value = 2L
        runCurrent()
        assertEquals(ProviderId.NEWPIPE, chain.resolve(third.source, third.sourceId).candidate.provider)
    }

    @Test
    fun `a plan sent last for rejected addresses gets its place back after an hour`() = runTest {
        val other = RemoteTrack(TrackSource.YOUTUBE, "kArmejTFEuo", "Queso azul", "Lila", durationMs = 180_000)
        val third = RemoteTrack(TrackSource.YOUTUBE, "J7p4bzqLvCw", "Luces", "Semana", durationMs = 200_000)
        remoteTracks.upsert(listOf(song, other, third))
        val chain = chain()
        listOf(song, other).forEach {
            chain.resolve(it.source, it.sourceId)
            chain.reportPlaybackFailure(it.source, it.sourceId, "ERROR_CODE_IO_BAD_HTTP_STATUS")
        }
        assertEquals(ProviderId.INNERTUBE, chain.resolve(third.source, third.sourceId).candidate.provider)

        now += 61.minutes.inWholeMilliseconds
        chain.reportPlaybackFailure(third.source, third.sourceId, "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED")
        assertEquals(ProviderId.NEWPIPE, chain.resolve(third.source, third.sourceId).candidate.provider)
    }

    @Test
    fun `plan A failing falls through to plan C right away and records the failure`() = runTest {
        saveSong()
        newPipe.fail = true
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.INNERTUBE, resolved.candidate.provider)
        assertFalse(healthStore.events.value.first { it.provider == ProviderId.NEWPIPE }.success)
        assertTrue(healthStore.events.value.first { it.provider == ProviderId.INNERTUBE }.success)
        assertEquals(0, ytDlp.calls)
    }

    @Test
    fun `without an own service, volunteer servers still answer when plans A and C fail`() = runTest {
        saveSong()
        settings.current.value = AppSettings(streaming = StreamingSettings())
        newPipe.fail = true
        piped.fail = true
        assertEquals(ProviderId.YTDLP, chain().resolve(song.source, song.sourceId).candidate.provider)
    }

    @Test
    fun `a provider retired by the signed policy is skipped and the next plan answers`() = runTest {
        saveSong()
        val policy = object : SourcePolicySource {
            override val current = SourcePolicy(blockedProviders = setOf(ProviderId.NEWPIPE))
            override suspend fun refreshIfStale() = Unit
        }
        assertEquals(ProviderId.INNERTUBE, chain(policy).resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(0, newPipe.calls)
    }

    @Test
    fun `when plan A takes more than 3 seconds plan C is asked too and the first to answer wins`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolveCandidates(song)
        newPipe.delayMs = 5_000
        piped.delayMs = 500

        assertEquals(ProviderId.INNERTUBE, chain.resolveCandidates(song).first().provider)
        assertEquals("a los 3,5 s, no a los 5", 3_500L, currentTime)
        // A NewPipe no se le anota nada: no falló, solo llegó segundo.
        assertTrue(healthStore.events.value.none { it.provider == ProviderId.NEWPIPE && !it.success })
        assertEquals(0, ytDlp.calls)
    }

    @Test
    fun `a slow plan A is not dropped when it still answers before the backups`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolveCandidates(song)
        // Teléfono lento: NewPipe tarda 5 s; el C falla y el B (servidor público) tardaría 8 s.
        newPipe.delayMs = 5_000
        piped.fail = true
        ytDlp.delayMs = 8_000

        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
        assertEquals(5_000L, currentTime)
        assertTrue(healthStore.events.value.none { it.error == "Tiempo agotado" })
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
    fun `a song left ready ahead gets more time and does not block the plan`() = runTest {
        saveSong()
        val chain = chain()
        chain.resolveCandidates(song)
        // Más de los 3 s de la que suena, menos de los 10 s de la que se deja lista (radio, búsquedas y precarga a la vez).
        newPipe.delayMs = 5_000
        chain.prefetch(listOf(song.source to song.sourceId))

        assertEquals(ProviderId.NEWPIPE, chain.lastServed(song.source, song.sourceId)?.candidate?.provider)
        assertTrue("sin fallos de NewPipe", healthStore.events.value.none { it.provider == ProviderId.NEWPIPE && !it.success })
    }

    @Test
    fun `the order is the same on every phone, whatever each plan did lately`() = runTest {
        saveSong()
        val chain = chain()
        // NewPipe falla dos veces (sin abrir el interruptor) mientras el C responde: NewPipe sigue siendo el primero.
        newPipe.fail = true
        repeat(2) { chain.resolveCandidates(song) }
        newPipe.fail = false
        val before = newPipe.calls

        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
        assertEquals(before + 1, newPipe.calls)
    }

    @Test
    fun `a song that youtube does not have is not blamed on the plan`() = runTest {
        saveSong()
        val chain = chain()
        newPipe.unavailable = true
        piped.unavailable = true
        ytDlp.unavailable = true
        repeat(config.failuresToOpenCircuit + 1) { runCatching { chain.resolveCandidates(song) } }

        // Borrada o bloqueada en el país: el interruptor sigue cerrado y la próxima canción va a NewPipe como siempre.
        assertEquals(config.failuresToOpenCircuit + 1, newPipe.calls)
        assertTrue(healthStore.events.value.none { it.provider.source == TrackSource.YOUTUBE && !it.success })
        newPipe.unavailable = false
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `a song left ready ahead that runs out of time does not block the plan`() = runTest {
        saveSong()
        val chain = chain()
        // Red lenta al abrir Inicio: la precarga se pasa de tiempo varias veces...
        newPipe.delayMs = 60_000
        repeat(config.failuresToOpenCircuit + 1) { i -> chain.prefetch(listOf(TrackSource.YOUTUBE to "otra$i")) }

        // ...pero NewPipe no queda bloqueado para la canción que tocas.
        assertTrue(healthStore.events.value.none { it.provider == ProviderId.NEWPIPE && !it.success })
        newPipe.delayMs = 0
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `audio cut by the phone network blocks the plan only briefly`() = runTest {
        val chain = chain()
        // La cola ya resuelta y, con los datos que van y vienen, se cortan tres seguidas.
        val ids = List(config.failuresToOpenCircuit) { "s$it" }
        ids.forEach { chain.resolve(TrackSource.YOUTUBE, it) }
        ids.forEach { chain.reportPlaybackFailure(TrackSource.YOUTUBE, it, "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED") }
        runCurrent()
        assertFalse(health.tryAcquire(ProviderId.NEWPIPE))
        // Con la red de vuelta se le pregunta a los 30 s, no a los 15 min.
        now += config.networkCooldown.inWholeMilliseconds
        assertTrue(health.tryAcquire(ProviderId.NEWPIPE))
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
        assertEquals(ProviderId.INNERTUBE, chain.resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(2, newPipe.calls)
    }

    @Test
    fun `after its audio is rejected while playing, the same plan is not asked again for that song`() = runTest {
        saveSong()
        val chain = chain()
        assertEquals(ProviderId.NEWPIPE, chain.resolve(song.source, song.sourceId).candidate.provider)

        // YouTube contestó 403 a la URL de NewPipe: el reintento no vuelve a NewPipe (daría otra URL igual).
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.INNERTUBE, chain.resolve(song.source, song.sourceId).candidate.provider)
        assertEquals(1, newPipe.calls)

        // Si el de respaldo también falla, sigue el siguiente plan.
        chain.reportPlaybackFailure(song.source, song.sourceId, "HTTP 403")
        assertEquals(ProviderId.YTDLP, chain.resolve(song.source, song.sourceId).candidate.provider)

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
        listOf(ProviderId.NEWPIPE, ProviderId.INNERTUBE, ProviderId.YTDLP).forEach { expected ->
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

        assertEquals(ProviderId.INNERTUBE, resolved.candidate.provider)
        assertEquals("URL no permitida", healthStore.events.value.first { it.provider == ProviderId.NEWPIPE }.error)
    }

    @Test
    fun `turned off providers are skipped`() = runTest {
        saveSong()
        settings.updateStreaming { it.copy(newPipeEnabled = false) }
        val resolved = chain().resolve(song.source, song.sourceId)

        assertEquals(ProviderId.INNERTUBE, resolved.candidate.provider)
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
    fun `a failed preparation does not touch the score and the first song still goes to plan A`() = runTest {
        saveSong()
        newPipe.prepareFails = true
        val chain = chain()
        chain.prepare()

        assertTrue(healthStore.events.value.isEmpty())
        assertEquals(health.score(ProviderId.YTDLP), health.score(ProviderId.NEWPIPE), 0.0)
        assertEquals(ProviderId.NEWPIPE, chain.resolveCandidates(song).first().provider)
    }

    @Test
    fun `preparing does not shorten the limit of the first song`() = runTest {
        saveSong()
        val chain = chain()
        chain.prepare()

        // Preparar adelanta solo una parte: 5 s siguen cabiendo en los 10 s de NewPipe (los respaldos fallan aquí).
        newPipe.delayMs = 5_000
        piped.fail = true
        ytDlp.fail = true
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

    private inner class FakeProvider(override val id: ProviderId) : SourceProvider {
        var fail = false
        var unavailable = false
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
            if (unavailable) throw SongUnavailableException("no está en YouTube")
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
