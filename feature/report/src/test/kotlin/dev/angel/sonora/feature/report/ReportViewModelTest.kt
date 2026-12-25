package dev.angel.sonora.feature.report

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.playback.AudioInsights
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.playback.PlayedInsight
import dev.angel.sonora.core.domain.repository.CrashLog
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.StartupEntry
import dev.angel.sonora.core.testing.FakeAppNotes
import dev.angel.sonora.core.testing.FakeAudioRouteMonitor
import dev.angel.sonora.core.testing.FakeCastController
import dev.angel.sonora.core.testing.FakeDiagnostics
import dev.angel.sonora.core.testing.FakeDownloadStore
import dev.angel.sonora.core.testing.FakeIaModels
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeLibraryScanner
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakePlaylistRepository
import dev.angel.sonora.core.testing.FakeProblemLog
import dev.angel.sonora.core.testing.FakeSelfCheck
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeStartupLog
import dev.angel.sonora.core.testing.FakeStreamResolver
import dev.angel.sonora.core.testing.MainDispatcherRule
import java.io.IOException
import java.net.UnknownHostException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private class FakeCrashLog(var saved: String? = null) : CrashLog {
        var discards = 0

        override suspend fun pending() = saved

        override fun discard() {
            discards++
            saved = null
        }
    }

    private val crashes = FakeCrashLog()
    private val cast = FakeCastController()
    private val problems = FakeProblemLog()
    private val startups = FakeStartupLog()
    private var audio = AudioInsights()
    private val insights = object : PlaybackInsights {
        override fun audio() = audio
    }

    private var statuses: Flow<List<ProviderStatus>> = flowOf(emptyList())
    private val providers = object : ProviderDiagnostics {
        override fun observe(): Flow<List<ProviderStatus>> = statuses
    }

    private val names = ReportNames(
        ReportLabels("Problema", "Dónde", "Antes", "Canción", "Descripción", "Código"),
        kind = { it.name },
        screen = { it.name },
    )

    private val playback = FakePlaybackController()
    private val library = FakeLibraryRepository()
    private val log = FakeDiagnostics()

    private fun viewModel() = ReportViewModel(
        context = ApplicationProvider.getApplicationContext(),
        playback = playback,
        library = library,
        resolver = FakeStreamResolver(),
        crashes = crashes,
        problems = problems,
        notes = FakeAppNotes(mutableListOf("2026-12-23 10:00 · pantalla 12 min")),
        selfCheck = FakeSelfCheck(listOf("Base de datos: bien")),
        log = log,
        collector = ReportCollector(
            context = ApplicationProvider.getApplicationContext(),
            playback = playback,
            library = library,
            providers = providers,
            settings = FakeSettingsRepository(),
            problems = problems,
            startups = startups,
            log = log,
            insights = insights,
            routes = FakeAudioRouteMonitor(),
            downloads = FakeDownloadStore(),
            playlists = FakePlaylistRepository(),
            scanner = FakeLibraryScanner(),
            cast = cast,
            ia = FakeIaModels(),
        ),
    )

    private fun ReportMail.file(name: String): String? = files.firstOrNull { it.name == name }?.text

    private suspend fun ReportViewModel.technical() = JSONObject(mail(names).file("datos-tecnicos.json")!!)

    @Test
    fun `after a crash the report starts on telling what happened, already marked as a crash`() = runTest {
        crashes.saved = "Surco 2.0.21 (221)\nIllegalStateException: se rompió"

        val state = viewModel().state.value

        assertEquals(ReportKind.CRASH, state.kind)
        assertEquals(ReportStep.DETAILS, state.step)
        assertEquals(crashes.saved, state.crash)
    }

    @Test
    fun `the crash goes in the email with the form and the recorded failures, and is only forgotten when it is done`() = runTest {
        crashes.saved = "IllegalStateException: se rompió"
        repeat(2) { problems.record(ErrorCode.DATA_AUTO_BACKUP, IOException("sin permiso")) }
        val model = viewModel()
        model.setDescription("Se cerró al abrir la radio")

        val mail = model.mail(names)

        assertEquals("IllegalStateException: se rompió", mail.file("cierre.txt"))
        assertTrue(mail.body.contains("Se cerró al abrir la radio"))
        assertTrue("el correo ya dice qué falló", mail.body.contains("Fallos anotados: DAT-03·R13 (2)"))
        val problem = JSONObject(mail.file("datos-tecnicos.json")!!).getJSONArray("problemas").getJSONObject(0)
        assertEquals("DAT-03·R13", problem.getString("codigo"))
        assertEquals(2, problem.getInt("veces"))

        // Abrir el correo no es mandarlo: si se cierra ahí, el cierre se vuelve a ofrecer.
        assertNull("las gracias esperan a que el correo se abra", model.state.value.sent)
        model.opened(mail)
        assertEquals(mail, model.state.value.sent)
        assertEquals(0, crashes.discards)
        assertEquals("IllegalStateException: se rompió", viewModel().state.value.crash)
        model.finish()
        assertEquals(1, crashes.discards)
        assertNull(viewModel().state.value.crash)
    }

    @Test
    fun `the summary to read first tells the report, the failures, the check and how it was used`() = runTest {
        problems.record(ErrorCode.PLAY_SONG, UnknownHostException())
        val model = viewModel()
        model.setDescription("No suena")

        val files = model.mail(names).files

        assertEquals("LEEME.txt", files.first().name)
        val summary = files.first().text
        for (part in listOf("No suena", "GRAVE  REP-01·R01", ErrorCode.PLAY_SONG.what, "Base de datos: bien", "pantalla 12 min")) {
            assertTrue("falta $part", summary.contains(part))
        }
    }

    @Test
    fun `with the database out of reach the report still goes, and says what could not be read`() = runTest {
        // Con el teléfono lleno "Enviar reporte" no hacía nada ni decía por qué: justo cuando más hace falta avisar.
        statuses = flow { throw IOException("sin espacio") }

        val technical = viewModel().technical()

        assertEquals("no se pudo leer: java.io.IOException", technical.getString("planes"))
        assertTrue(technical.getJSONObject("estadoTelefono").has("memoriaLibreMb"))
    }

    @Test
    fun `without technical data only what the person wrote goes`() = runTest {
        problems.record(ErrorCode.PLAY_SONG, UnknownHostException())
        val model = viewModel()
        model.setIncludeTechnical(false)
        model.setDescription("Un detalle")

        val mail = model.mail(names)

        assertEquals(listOf("LEEME.txt"), mail.files.map { it.name })
        assertFalse(mail.body.contains("REP-01"))
        assertTrue(mail.file("LEEME.txt")!!.contains("Un detalle"))
    }

    @Test
    fun `without a crash the report starts at the beginning and attaches nothing`() = runTest {
        val model = viewModel()

        assertEquals(ReportStep.KIND, model.state.value.step)
        assertNull(model.mail(names).file("cierre.txt"))
        model.finish()
        assertEquals(0, crashes.discards)
    }

    @Test
    fun `the report says how the audio is decoded and comes out, and the recent songs without names when the song is left out`() = runTest {
        audio = AudioInsights(
            decoder = "c2.mtk.opus.decoder",
            input = "audio/opus · 48000 Hz · 2 canales",
            output = "PCM 16 bits · 48000 Hz · 2 canales",
            effectsActive = true,
            normalizationDb = 3.04f,
            underruns = 2,
            recent = listOf(PlayedInsight("Canción", "Artista", "youtube", decoder = "c2.mtk.opus.decoder", startedAtMs = 0)),
        )
        val model = viewModel()
        model.setIncludeSong(false)

        val technical = model.technical()

        val sound = technical.getJSONObject("audio")
        assertEquals("c2.mtk.opus.decoder", sound.getString("decodificador"))
        assertEquals("PCM 16 bits · 48000 Hz · 2 canales", sound.getString("sale"))
        assertEquals(3.0, sound.getDouble("normalizacionDb"), 0.0)
        assertEquals(2, sound.getInt("cortes"))
        assertEquals("SPEAKER", sound.getString("salidaPor"))
        assertTrue(technical.getJSONObject("ajustesAudio").getBoolean("normalizar"))
        val recent = technical.getJSONArray("cancionesRecientes").getJSONObject(0)
        assertEquals("youtube", recent.getString("fuente"))
        assertFalse(recent.has("titulo"))
        assertTrue(technical.getJSONObject("estadoTelefono").has("memoriaLibreMb"))
    }

    @Test
    fun `the start-up times used for testing are not in the report of the stable version`() = runTest {
        startups.entries = listOf(StartupEntry("youtube", "newpipe", 12, fromCache = true, cold = false, soundMs = 140))

        val technical = viewModel().technical()

        assertFalse(technical.has("arranques"))
    }

    @Test
    fun `the report also tells how the rest of the app is, without the name of the device it is casting to`() = runTest {
        cast.connect(CastDevice(id = "uuid:1", name = "Xbox de Ana", model = "Xbox One"))

        val technical = viewModel().technical()

        for (section in listOf("app", "pantallaYTema", "biblioteca", "descargas", "recomendaciones", "fuentes", "permisos")) {
            assertTrue("falta $section", technical.has(section))
        }
        val casting = technical.getJSONObject("transmision")
        assertEquals("xbox (Play To)", casting.getString("conectado"))
        assertFalse(technical.toString().contains("Ana"))
        assertEquals(0, technical.getJSONObject("descargas").getInt("fallidas"))
    }
}
