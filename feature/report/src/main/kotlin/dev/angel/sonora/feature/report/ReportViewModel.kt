package dev.angel.sonora.feature.report

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.SupportSummary
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.repository.AppNotes
import dev.angel.sonora.core.domain.repository.CrashLog
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SelfCheck
import dev.angel.sonora.core.domain.streaming.StreamResolver
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Los pasos del reporte: qué pasó, dónde, la captura (opcional) y contarlo. */
enum class ReportStep { KIND, WHERE, SCREENSHOT, DETAILS }

data class ReportUiState(
    val step: ReportStep = ReportStep.KIND,
    val kind: ReportKind? = null,
    val screens: List<Screen> = emptyList(),
    val screen: Screen? = null,
    val song: ReportSong? = null,
    val includeSong: Boolean = true,
    val screenshot: Uri? = null,
    val marks: List<Offset> = emptyList(),
    val description: String = "",
    val includeTechnical: Boolean = true,
    /** El reporte del último cierre inesperado: se adjunta al correo y se borra del teléfono al terminar. */
    val crash: String? = null,
    /** Ya se abrió el correo con esto: se puede abrir otra vez o guardar una copia. */
    val sent: ReportMail? = null,
)

/**
 * "Reportar un problema": en cuatro pasos cortos, con botones en vez de un formulario. Lo que la app sabe sola (por
 * dónde pasaste, la canción y el plan que la dio, versión, teléfono) va sin que nadie lo escriba; la persona solo
 * elige y, si quiere, marca en una captura dónde está el problema. No se manda nada hasta que toca Enviar en su
 * app de correo, y nunca claves ni direcciones de servicios.
 */
@HiltViewModel
class ReportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playback: PlaybackController,
    private val library: LibraryRepository,
    private val resolver: StreamResolver,
    private val crashes: CrashLog,
    private val problems: ProblemLog,
    private val notes: AppNotes,
    private val selfCheck: SelfCheck,
    private val log: Diagnostics,
    private val collector: ReportCollector,
) : ViewModel(screenScope()) {

    private val trail = ReportTrail.recent()
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<ReportUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { _state.update { it.copy(song = currentSong()) } }
        // Se llega desde el aviso de cierre (o había uno sin mandar): ya se sabe qué pasó, se pasa a contarlo.
        viewModelScope.launch {
            val crash = crashes.pending() ?: return@launch
            _state.update { it.copy(crash = crash, kind = ReportKind.CRASH, step = ReportStep.DETAILS) }
        }
    }

    private fun initialState(): ReportUiState {
        val screens = trail.map { it.screen }.filter { it != Screen.OTHER }.distinct().take(MAX_SCREENS)
            .ifEmpty { listOf(Screen.HOME) }
        // Se llega desde Ajustes: casi siempre el problema fue en la pantalla de antes.
        val guess = screens.firstOrNull { it != Screen.SETTINGS } ?: screens.first()
        return ReportUiState(screens = screens, screen = guess)
    }

    fun choose(kind: ReportKind) = _state.update { it.copy(kind = kind, step = ReportStep.WHERE) }

    fun chooseScreen(screen: Screen) = _state.update { it.copy(screen = screen) }

    fun setIncludeSong(include: Boolean) = _state.update { it.copy(includeSong = include) }

    fun setScreenshot(uri: Uri?) = _state.update { it.copy(screenshot = uri, marks = emptyList()) }

    fun mark(at: Offset) = _state.update { it.copy(marks = it.marks + at) }

    fun clearMarks() = _state.update { it.copy(marks = emptyList()) }

    fun setDescription(text: String) = _state.update { it.copy(description = text.take(MAX_DESCRIPTION)) }

    fun setIncludeTechnical(include: Boolean) = _state.update { it.copy(includeTechnical = include) }

    fun next() = _state.update { state -> state.copy(step = ReportStep.entries.getOrElse(state.step.ordinal + 1) { state.step }) }

    /** false si ya está en el primer paso (entonces "atrás" sale del reporte). */
    fun back(): Boolean {
        val current = _state.value.step
        if (current == ReportStep.KIND) return false
        _state.update { it.copy(step = ReportStep.entries[current.ordinal - 1]) }
        return true
    }

    /** El correo listo; [names] pone en palabras el tipo y las pantallas. */
    suspend fun mail(names: ReportNames): ReportMail {
        val state = _state.value
        val code = ReportText.newCode(System.currentTimeMillis())
        val song = state.song.takeIf { state.includeSong }
        val draft = ReportDraft(
            code = code,
            kind = state.kind ?: ReportKind.OTHER,
            kindLabel = names.kind(state.kind ?: ReportKind.OTHER),
            screen = state.screen ?: Screen.OTHER,
            screenLabel = names.screen(state.screen ?: Screen.OTHER),
            trail = trail.drop(1).take(TRAIL_IN_BODY).reversed().map { names.screen(it.screen) },
            song = song,
            description = state.description,
            appVersion = appVersion(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            android = Build.VERSION.RELEASE,
        )
        val mail = if (state.includeTechnical) withTechnical(draft, names.labels) else plain(draft, names.labels)
        return mail.copy(screenshot = state.screenshot, marks = state.marks)
    }

    /** El correo se abrió. Hasta aquí se dan las gracias: con el teléfono lleno, el archivo puede no llegar a prepararse. */
    fun opened(mail: ReportMail) = _state.update { it.copy(sent = mail) }

    /** Sin datos técnicos: solo lo que contó la persona (y el cierre, que ella vio que va adjunto). */
    private fun plain(draft: ReportDraft, labels: ReportLabels): ReportMail {
        val body = ReportText.body(draft, labels)
        val files = listOfNotNull(PackedFile("LEEME.txt", body), crashFile())
        return ReportMail(draft.code, ReportText.subject(draft), body, files)
    }

    private suspend fun withTechnical(draft: ReportDraft, labels: ReportLabels): ReportMail {
        val counts = problems.counts()
        val body = ReportText.body(draft.copy(codes = SupportSummary.codes(counts)), labels)
        val summary = SupportSummary.text(
            title = "REPORTE DE SURCO ${draft.code}",
            report = body,
            notes = SupportSummary.Notes(counts, problems.recent(), selfCheck.last(), notes.sessions()),
            time = ReportText::time,
        )
        val files = listOfNotNull(
            PackedFile("LEEME.txt", summary),
            crashFile(),
            log.text()?.let { PackedFile("registro.txt", it) },
            PackedFile("datos-tecnicos.json", collector.collect(draft, trail)),
        )
        return ReportMail(draft.code, ReportText.subject(draft), body, files)
    }

    private fun crashFile(): PackedFile? = _state.value.crash?.let { PackedFile("cierre.txt", it) }

    /**
     * Terminó de mandarlo ("Listo"): ahora sí se olvida el cierre. Antes se borraba al abrir el correo, y quien se
     * arrepentía ahí lo perdía.
     */
    fun finish() {
        if (_state.value.crash != null) crashes.discard()
    }

    private suspend fun currentSong(): ReportSong? {
        val item = playback.state.value.current ?: return null
        val track = library.getTracks(listOf(item.trackId)).firstOrNull()
        val served = track?.let { RemoteTrack.parseUri(it.uri) }?.let { (source, id) -> resolver.lastServed(source, id) }
        val format = playback.state.value.format?.let { stream ->
            listOfNotNull(stream.mimeType, stream.bitrateKbps?.let { "$it kbps" }).joinToString(" · ")
        }
        return ReportSong(
            title = item.title,
            artist = item.artist,
            uri = track?.uri.orEmpty(),
            provider = served?.candidate?.provider?.name,
            format = format?.takeIf { it.isNotBlank() },
        )
    }

    private fun appVersion(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private companion object {
        const val MAX_SCREENS = 5
        const val TRAIL_IN_BODY = 3
        const val MAX_DESCRIPTION = 2_000
    }
}

/** Los nombres en el idioma de la app: los pone la pantalla. */
class ReportNames(val labels: ReportLabels, val kind: (ReportKind) -> String, val screen: (Screen) -> String)
