package dev.angel.sonora.feature.report

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.PlaybackState
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.SleepTimer
import dev.angel.sonora.core.domain.playback.BROWSER_DEVICE
import dev.angel.sonora.core.domain.playback.CastStatus
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_PERMISSION
import dev.angel.sonora.core.domain.playback.LOCAL_NETWORK_SDK
import dev.angel.sonora.core.domain.playback.isXbox
import dev.angel.sonora.core.domain.recommendation.IaDownload
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * El resto de la app en el reporte (pedido del dueño, 20/12: "no es solo para ese problema, sino para todo lo demás"):
 * la app misma (desde cuándo está abierta), la pantalla, la biblioteca, las descargas, la transmisión, las
 * recomendaciones, las fuentes encendidas y los permisos. Solo números, estados y sí/no: ni títulos, ni nombres de
 * aparatos o carpetas, ni claves o direcciones.
 */
internal object ReportApp {

    /** Lo que se ve en el reproductor y lo que cambia qué suena después. */
    fun player(play: PlaybackState): JSONObject = JSONObject()
        .put("sonando", play.isPlaying)
        .put("cargando", play.isBuffering)
        .put("enCola", play.queue.size)
        .put("posicion", play.currentIndex)
        .put("aleatorio", play.shuffleEnabled)
        .put("repetir", play.repeatMode.name)
        .put("temporizador", play.sleepTimer?.let(::timer))
        .put("error", play.error?.toString())
        .put("formato", play.format?.toString())

    /** Desde cuándo está instalada y abierta: un cierre que nadie vio deja la app "abierta hace 0 min". */
    fun app(context: Context, experimental: Boolean): JSONObject {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val now = System.currentTimeMillis()
        return JSONObject()
            .put("codigoVersion", info?.let(PackageInfoCompat::getLongVersionCode))
            .put("experimental", experimental)
            .put("instaladaHaceDias", info?.let { (now - it.firstInstallTime) / DAY_MS })
            .put("actualizadaHaceMin", info?.let { (now - it.lastUpdateTime) / MINUTE_MS })
            .put("abiertaHaceMin", (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / MINUTE_MS)
    }

    /** Cómo se ve: tamaño, letra, tema y lo que mueve la fluidez. */
    fun display(context: Context, settings: AppSettings): JSONObject {
        val config = context.resources.configuration
        val screen = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val animations = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrNull()
        return JSONObject()
            .put("anchoDp", config.screenWidthDp)
            .put("altoDp", config.screenHeightDp)
            .put("densidadDpi", context.resources.displayMetrics.densityDpi)
            .put("escalaLetra", round(config.fontScale))
            .put("horizontal", config.orientation == Configuration.ORIENTATION_LANDSCAPE)
            .put("sistemaOscuro", config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            .put("tema", settings.themeMode.name)
            .put("colorDinamico", settings.dynamicColor)
            .put("paleta", settings.pastelPalette)
            .put("rendimiento", settings.performanceMode.name)
            .put("hzPedidos", settings.refreshRateHz)
            .put("hzPantalla", screen?.refreshRate?.let(::round))
            .put("animaciones", animations?.let(::round))
            .put("visualizador", settings.visualizer)
            .put("ordenBloqueado", settings.reorderLocked)
    }

    /** La música del teléfono y lo que se guarda en la carpeta Surco. */
    fun library(settings: AppSettings, tracks: Int, playlists: Int, phoneAccess: Boolean, scan: ScanState, progress: ScanProgress?) =
        JSONObject()
            .put("canciones", tracks)
            .put("listas", playlists)
            .put("accesoMusicaTelefono", phoneAccess)
            .put("carpetasElegidas", settings.musicFolders.size)
            .put("carpetasQuitadas", settings.excludedFolders.size)
            .put("escaneo", progress?.let { "escaneando ${it.done}/${it.total}" } ?: scan(scan))
            .put("respaldoAutomatico", settings.autoBackupFolder != null)
            .put("descargasEnCarpetaSurco", settings.downloadsShared)
            .put("historialEnCarpeta", settings.historyInDataFolder)
            .put("historialPausado", settings.recommendations.historyPaused)

    /** Cuántas hay en cada estado y los últimos fallos (el motivo, sin URLs, y de qué plan). */
    fun downloads(all: List<Download>, settings: AppSettings, nowMs: Long): JSONObject {
        val count = all.groupingBy { it.state }.eachCount()
        val failures = all.filter { it.state == DownloadState.FAILED }.sortedByDescending { it.createdAtMs }.take(MAX_FAILURES)
        return JSONObject()
            .put("hechas", count[DownloadState.DONE] ?: 0)
            .put("enCola", count[DownloadState.QUEUED] ?: 0)
            .put("bajando", count[DownloadState.RUNNING] ?: 0)
            .put("fallidas", count[DownloadState.FAILED] ?: 0)
            .put("limiteMb", settings.streaming.downloadLimitMb)
            .put("guardarMasEscuchadas", settings.streaming.keepTopPlayed)
            .put("guardarSoloCargando", settings.streaming.keepWhileCharging)
            .put(
                "ultimosFallos",
                JSONArray(
                    failures.map { failed ->
                        JSONObject()
                            .put("error", failed.error)
                            .put("plan", failed.provider?.name)
                            .put("fuente", failed.track.source.name)
                            .put("pedidaHaceMin", (nowMs - failed.createdAtMs) / MINUTE_MS)
                    },
                ),
            )
    }

    /** A qué tipo de aparato se transmite; sin su nombre (puede llevar el de la persona). */
    fun cast(status: CastStatus): JSONObject {
        val connected = status.connected
        val kind = when {
            connected == null -> null
            connected.id == BROWSER_DEVICE.id -> "navegador"
            connected.isXbox -> "xbox (Play To)"
            else -> "dlna"
        }
        return JSONObject()
            .put("conectado", kind)
            .put("paginaAbierta", status.browserAddress != null)
            .put("buscando", status.searching)
            .put("aparatosEnRed", status.devices.size)
            .put("xboxEnRed", status.devices.any { it.isXbox })
            .put("error", status.error?.name)
    }

    /** Con qué se arman los mixes y en qué va el modelo IA. */
    fun recommendations(ia: IaModelsState, settings: AppSettings): JSONObject = JSONObject()
        .put("algoritmo", ia.algorithm.name)
        .put("iaInstalada", JSONObject(ia.installed.mapKeys { it.key.key }))
        .put("descargaIa", iaDownload(ia.download))
        .put("iaSoloWifi", ia.wifiOnly)
        .put("llaveIa", key(ia.key))
        .put("rareza", ia.rarity.name)
        .put("bienvenidaHecha", settings.recommendations.onboardingDone)
        .put("idiomasAgregados", settings.recommendations.languages.size)

    /** Qué fuentes están encendidas: de las que llevan clave o dirección, solo si están puestas (nunca cuáles). */
    fun sources(settings: AppSettings): JSONObject {
        val streaming = settings.streaming
        return JSONObject()
            .put("newPipe", streaming.newPipeEnabled)
            .put("innerTube", streaming.innerTubeEnabled)
            .put("servidoresPublicos", streaming.publicServersAllowed)
            .put("ytDlpPropio", streaming.ytDlpUrl.isNotBlank())
            .put("audius", streaming.audiusEnabled)
            .put("jamendo", streaming.jamendoEnabled && streaming.jamendoClientId.isNotBlank())
            .put("archive", streaming.archiveEnabled)
            .put("claveLastFm", streaming.lastFmApiKey.isNotBlank())
            .put("claveAcoustId", streaming.acoustIdKey.isNotBlank())
            .put("letras", JSONArray(settings.lyricsSources.map { it.key }))
            .put("videos", settings.hiddenVideos)
            .put("saltarPatrocinios", settings.skipSponsors)
            .put("audioDeVideoEnSegundoPlano", settings.videoBackgroundAudio)
    }

    /** Los permisos que, si faltan, hacen que algo "no funcione" sin aviso claro. */
    fun permissions(context: Context): JSONObject {
        fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        val music = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return JSONObject()
            .put("notificaciones", NotificationManagerCompat.from(context).areNotificationsEnabled())
            .put("musicaDelTelefono", granted(music))
            .put(
                "todosLosArchivos",
                runCatching {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
                }.getOrNull(),
            )
            .put("redLocal", if (Build.VERSION.SDK_INT >= LOCAL_NETWORK_SDK) granted(LOCAL_NETWORK_PERMISSION) else null)
    }

    /** Por qué Android cerró la app las últimas veces (ver ProcessExits), del más nuevo al más viejo. */
    fun exits(context: Context, nowMs: Long): JSONArray = JSONArray(
        ProcessExits.recent(context, MAX_EXITS).map { exit ->
            JSONObject()
                .put("haceMin", (nowMs - exit.atMs) / MINUTE_MS)
                .put("motivo", exit.reason)
                .put("detalle", exit.detail)
                .put("importancia", exit.importance)
                .put("musica", exit.music)
                .put("memoriaMb", exit.memoryMb)
                .put("proceso", exit.process)
        },
    )

    private fun timer(timer: SleepTimer): String = when (timer) {
        SleepTimer.EndOfTrack -> "al terminar la canción"
        is SleepTimer.At -> "en ${((timer.endsAtMs - System.currentTimeMillis()) / MINUTE_MS).coerceAtLeast(0)} min"
    }

    private fun scan(state: ScanState): String = when (state) {
        ScanState.Idle -> "sin escanear en esta sesión"
        ScanState.Scanning -> "escaneando"
        is ScanState.Done -> "hecho: ${state.trackCount} canciones (+${state.added}, -${state.removed})"
        is ScanState.Failed -> "falló: ${state.error}"
    }

    private fun iaDownload(download: IaDownload): String = when (download) {
        IaDownload.Idle -> "nada"
        is IaDownload.Waiting -> "esperando red (${download.variant.key})${if (download.retrying) ", reintentando" else ""}"
        is IaDownload.Running -> "bajando ${download.variant.key}: ${download.doneBytes / MB}/${download.totalBytes / MB} MB"
        is IaDownload.Failed -> "falló (${download.variant.key})"
    }

    private fun key(status: IaKeyStatus): String = when (status) {
        IaKeyStatus.NotNeeded -> "no hace falta"
        IaKeyStatus.Ready -> "lista"
        IaKeyStatus.Pending -> "pendiente"
        is IaKeyStatus.Rejected -> "rechazada: ${status.reason}"
    }

    private fun round(value: Float): Double = String.format(Locale.ROOT, "%.2f", value).toDouble()

    private const val MAX_FAILURES = 5
    private const val MAX_EXITS = 5
    private const val MINUTE_MS = 60_000L
    private const val DAY_MS = 86_400_000L
    private const val MB = 1_048_576L
}
