package dev.angel.sonora.feature.report

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.repository.CrashLog
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.ui.R as CoreR
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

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
    /** El reporte del último cierre inesperado: se adjunta al correo y, al mandarlo, se borra del teléfono. */
    val crash: String? = null,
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
    private val providers: ProviderDiagnostics,
    private val settings: SettingsRepository,
    private val problems: ProblemLog,
    private val startups: StartupLog,
    private val crashes: CrashLog,
    private val log: Diagnostics,
    private val insights: PlaybackInsights,
    private val routes: AudioRouteMonitor,
    private val downloads: DownloadStore,
    private val playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val cast: CastController,
    private val ia: IaModels,
) : ViewModel() {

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
    internal suspend fun mail(names: ReportNames): ReportMail {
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
        val diagnostics = if (state.includeTechnical) diagnostics(draft) else JSONObject().put("codigo", code).toString(2)
        val body = ReportText.body(draft, names.labels)
        // El cierre ya va en el correo: no se vuelve a ofrecer.
        if (state.crash != null) crashes.discard()
        // Con los datos técnicos va también el registro de diagnóstico (si está encendido y tiene algo).
        val appLog = if (state.includeTechnical) log.text() else null
        return ReportMail(code, ReportText.subject(draft), body, diagnostics, state.screenshot, state.marks, state.crash, appLog)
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

    /** El archivo técnico: lo mismo que el correo y lo que ayuda a reproducir el problema. */
    private suspend fun diagnostics(draft: ReportDraft): String {
        val now = System.currentTimeMillis()
        val play = playback.state.value
        val all = settings.settings.first()
        val streaming = all.streaming
        val steps = trail.map { step ->
            JSONObject().put("pantalla", step.screen.name).put("ruta", step.route).put("haceSeg", (now - step.atMs) / MS_PER_S)
        }
        val options = JSONObject()
            .put("calidad", streaming.streamQuality.name)
            .put("soloDescargadas", streaming.offlineMode)
            .put("descargarSoloWifi", streaming.downloadOnWifiOnly)
            .put("youtube", streaming.youtubeEnabled)
        val json = JSONObject()
            .put("codigo", draft.code)
            .put("tipo", draft.kind.code)
            .put("pantalla", draft.screen.name)
            .put("version", draft.appVersion)
            .put("telefono", draft.device)
            .put("android", "${draft.android} (API ${Build.VERSION.SDK_INT})")
            .put("idioma", context.resources.configuration.locales[0].toLanguageTag())
            .put("recorrido", JSONArray(steps))
            .put("reproductor", ReportApp.player(play))
            .put("ajustes", options)
        draft.song?.let { song ->
            val songJson = JSONObject().put("titulo", song.title).put("artista", song.artist)
            json.put("cancion", songJson.put("uri", song.uri).put("plan", song.provider).put("formato", song.format))
        }
        // Cómo suena por dentro y lo del teléfono que lo afecta (ver ReportTechnical).
        val audio = insights.audio()
        json.section("audio") { ReportTechnical.audio(context, audio, routes.route.value) }
        json.section("ajustesAudio") { ReportTechnical.audioSettings(all, play.speed) }
        json.section("cancionesRecientes") { ReportTechnical.recentSongs(audio.recent, withNames = draft.song != null, nowMs = now) }
        json.section("estadoTelefono") { ReportTechnical.phone(context) }
        json.put("registroEncendido", log.enabled.value)
        appSections(json, all, now)
        val plans = providers.observe().first().map { status ->
            JSONObject()
                .put("plan", status.provider.name)
                .put("activo", status.enabled)
                .put("estado", status.circuit.name)
                .put("exitos24h", status.successes24h)
                .put("fallos24h", status.failures24h)
                .put("ultimoError", status.lastError)
        }
        // Lo que la app resolvió sola sin avisar (una copia que no se guardó, un respaldo dañado).
        val failures = problems.recent().map { entry ->
            JSONObject().put("donde", entry.where).put("error", entry.error).put("haceSeg", (now - entry.atMs) / MS_PER_S)
        }
        json.put("planes", JSONArray(plans)).put("problemas", JSONArray(failures))
        startTimes()?.let { json.put("arranques", it) }
        return json.toString(2)
    }

    /** El resto de la app (ver ReportApp): pantalla, biblioteca, descargas, transmisión, recomendaciones y permisos. */
    private suspend fun appSections(json: JSONObject, all: AppSettings, now: Long) {
        val experimental = context.resources.getBoolean(CoreR.bool.show_test_tools)
        json.section("app") { ReportApp.app(context, experimental) }
        json.section("pantallaYTema") { ReportApp.display(context, all) }
        json.section("biblioteca") {
            ReportApp.library(
                settings = all,
                tracks = library.observeTrackCount().first(),
                playlists = playlists.observePlaylists().first().size,
                phoneAccess = scanner.phoneAccess.value,
                scan = scanner.state.value,
                progress = scanner.scanProgress.value,
            )
        }
        json.section("descargas") { ReportApp.downloads(downloads.observeAll().first(), all, now) }
        json.section("transmision") { ReportApp.cast(cast.status.value) }
        json.section("recomendaciones") { ReportApp.recommendations(ia.state.value, all) }
        json.section("fuentes") { ReportApp.sources(all) }
        json.section("permisos") { ReportApp.permissions(context) }
        json.section("cierresRecientes") { ReportApp.exits(context, now) }
    }

    /**
     * Cuánto tardó en sonar cada canción en línea (solo números, sin títulos). Herramienta de prueba: solo en la versión
     * experimental; en la estable, null (no va en el reporte).
     */
    private suspend fun startTimes(): JSONArray? {
        if (!context.resources.getBoolean(CoreR.bool.show_test_tools)) return null
        val entries = startups.recent().takeIf { it.isNotEmpty() } ?: return null
        return JSONArray(
            entries.map { entry ->
                JSONObject()
                    .put("fuente", entry.source)
                    .put("plan", entry.plan)
                    .put("resolverMs", entry.resolveMs)
                    .put("deCache", entry.fromCache)
                    .put("enFrio", entry.cold)
                    .put("sonarMs", entry.soundMs)
                    .put("audioEnCache", entry.audioCached)
            },
        )
    }

    private fun appVersion(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    private companion object {
        const val MAX_SCREENS = 5
        const val TRAIL_IN_BODY = 3
        const val MAX_DESCRIPTION = 2_000
        const val MS_PER_S = 1_000
    }
}

/**
 * Una parte del reporte: si el teléfono no deja leer algo (un fabricante que cambió Android), esa parte dice qué falló y
 * el resto del reporte sale igual.
 */
private inline fun JSONObject.section(name: String, build: () -> Any?) {
    put(name, runCatching(build).getOrElse { "no se pudo leer: ${it.javaClass.name}" })
}

/** Los nombres en el idioma de la app: los pone la pantalla. */
class ReportNames(val labels: ReportLabels, val kind: (ReportKind) -> String, val screen: (Screen) -> String)
