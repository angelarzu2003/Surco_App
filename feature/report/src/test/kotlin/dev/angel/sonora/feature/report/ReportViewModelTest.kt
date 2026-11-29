package dev.angel.sonora.feature.report

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.ProviderStatus
import dev.angel.sonora.core.domain.repository.CrashLog
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.StartupEntry
import dev.angel.sonora.core.testing.FakeDiagnostics
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakePlaybackController
import dev.angel.sonora.core.testing.FakeProblemLog
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeStartupLog
import dev.angel.sonora.core.testing.FakeStreamResolver
import dev.angel.sonora.core.testing.MainDispatcherRule
import java.io.IOException
import kotlinx.coroutines.flow.Flow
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
    private val problems = FakeProblemLog()
    private val startups = FakeStartupLog()

    private val providers = object : ProviderDiagnostics {
        override fun observe(): Flow<List<ProviderStatus>> = flowOf(emptyList())
    }

    private val names = ReportNames(
        ReportLabels("Problema", "Dónde", "Antes", "Canción", "Descripción", "Código"),
        kind = { it.name },
        screen = { it.name },
    )

    private fun viewModel() = ReportViewModel(
        context = ApplicationProvider.getApplicationContext(),
        playback = FakePlaybackController(),
        library = FakeLibraryRepository(),
        resolver = FakeStreamResolver(),
        providers = providers,
        settings = FakeSettingsRepository(),
        problems = problems,
        startups = startups,
        crashes = crashes,
        log = FakeDiagnostics(),
    )

    @Test
    fun `after a crash the report starts on telling what happened, already marked as a crash`() = runTest {
        crashes.saved = "Surco 2.0.21 (221)\nIllegalStateException: se rompió"

        val state = viewModel().state.value

        assertEquals(ReportKind.CRASH, state.kind)
        assertEquals(ReportStep.DETAILS, state.step)
        assertEquals(crashes.saved, state.crash)
    }

    @Test
    fun `the crash goes in the email with the form and the recorded failures, and then it is not offered again`() = runTest {
        crashes.saved = "IllegalStateException: se rompió"
        problems.record("copia-automatica", IOException("sin permiso"))
        val model = viewModel()
        model.setDescription("Se cerró al abrir la radio")

        val mail = model.mail(names)

        assertEquals("IllegalStateException: se rompió", mail.crash)
        assertTrue(mail.body.contains("Se cerró al abrir la radio"))
        val technical = JSONObject(mail.diagnostics)
        assertEquals("copia-automatica", technical.getJSONArray("problemas").getJSONObject(0).getString("donde"))
        assertEquals(1, crashes.discards)
        assertNull(viewModel().state.value.crash)
    }

    @Test
    fun `without a crash the report starts at the beginning and attaches nothing`() = runTest {
        val model = viewModel()

        assertEquals(ReportStep.KIND, model.state.value.step)
        assertNull(model.mail(names).crash)
        assertEquals(0, crashes.discards)
    }

    @Test
    fun `the start-up times used for testing are not in the report of the stable version`() = runTest {
        startups.entries = listOf(StartupEntry("youtube", "newpipe", 12, fromCache = true, cold = false, soundMs = 140))

        val technical = JSONObject(viewModel().mail(names).diagnostics)

        assertFalse(technical.has("arranques"))
    }
}
