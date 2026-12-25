package dev.angel.sonora.feature.report

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.playback.AudioRouteMonitor
import dev.angel.sonora.core.domain.playback.CastController
import dev.angel.sonora.core.domain.playback.PlaybackController
import dev.angel.sonora.core.domain.playback.PlaybackInsights
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.ProviderDiagnostics
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.ui.R as CoreR
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** Junta los datos técnicos del reporte: cómo está cada parte de la app y del teléfono en este momento. */
class ReportCollector @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playback: PlaybackController,
    private val library: LibraryRepository,
    private val providers: ProviderDiagnostics,
    private val settings: SettingsRepository,
    private val problems: ProblemLog,
    private val startups: StartupLog,
    private val log: Diagnostics,
    private val insights: PlaybackInsights,
    private val routes: AudioRouteMonitor,
    private val downloads: DownloadStore,
    private val playlists: PlaylistRepository,
    private val scanner: LibraryScanner,
    private val cast: CastController,
    private val ia: IaModels,
) {

    /** El archivo técnico: lo mismo que el correo y lo que ayuda a reproducir el problema. */
    suspend fun collect(draft: ReportDraft, trail: List<TrailStep>): String {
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
        json.section("planes") { plans() }
        // Lo que la app resolvió sola sin avisar (una copia que no se guardó, un respaldo dañado), con su código.
        val failures = problems.counts().map { count ->
            JSONObject().put("codigo", count.code).put("que", count.what.what).put("porque", count.reason.what)
                .put("veces", count.times).put("haceSeg", (now - count.lastMs) / MS_PER_S).put("version", count.version)
        }
        json.put("problemas", JSONArray(failures))
        startTimes()?.let { json.put("arranques", it) }
        return json.toString(2)
    }

    /** Cómo le ha ido a cada fuente en las últimas 24 horas. */
    private suspend fun plans() = JSONArray(
        providers.observe().first().map { status ->
            JSONObject()
                .put("plan", status.provider.name)
                .put("activo", status.enabled)
                .put("estado", status.circuit.name)
                .put("exitos24h", status.successes24h)
                .put("fallos24h", status.failures24h)
                .put("ultimoError", status.lastError)
        },
    )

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

    private companion object {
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
