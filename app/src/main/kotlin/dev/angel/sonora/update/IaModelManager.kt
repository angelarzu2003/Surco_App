package dev.angel.sonora.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.recommendation.IaDownload
import dev.angel.sonora.core.domain.recommendation.IaInstalled
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.engine.streaming.net.await
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONException

/**
 * Los modelos de IA en el teléfono (ADR 0035). Bajarlos, actualizarlos y usarlos lo decide el usuario (Ajustes →
 * Algoritmo de recomendación); de fábrica, solo con Wi-Fi. Se guardan en `ia/<modelo>` dentro de la carpeta Surco (así
 * sobreviven a reinstalar la app) o, sin permiso, en la carpeta propia de la app.
 */
@Singleton
class IaModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val userData: UserDataFolder,
    private val diagnostics: Diagnostics,
) : IaModels {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val work by lazy { WorkManager.getInstance(context) }

    private val _state = MutableStateFlow(
        IaModelsState(algorithm = savedAlgorithm(), installedInfo = scanInstalled(), wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true)),
    )
    override val state: StateFlow<IaModelsState> = _state.asStateFlow()

    @Volatile private var published: Map<IaVariant, IaReleases.Published> = emptyMap()

    @Volatile private var lastRefreshMs = 0L

    /** Los confirmados que trae la app más la última lista publicada que se bajó. */
    @Volatile private var listedAiArtists: Set<String> = IaReleases.BUILT_IN_AI_ARTISTS

    init {
        scope.launch { work.getWorkInfosForUniqueWorkFlow(WORK_NAME).collect { infos -> onWork(infos.firstOrNull()) } }
        scope.launch {
            listedAiArtists = IaReleases.BUILT_IN_AI_ARTISTS + readAiList()
            refreshAiList()
        }
    }

    override fun aiArtists(): Set<String> = listedAiArtists

    /** Una vez al día: la lista publicada de artistas de música hecha con IA (unos KB; sin ella sigue la guardada). */
    internal suspend fun refreshAiList() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LIST_CHECKED, 0) < LIST_EVERY_MS) return
        val text = try {
            client.newCall(Request.Builder().url(IaReleases.AI_LIST_URL).build()).await().use { response ->
                if (response.isSuccessful) response.body.string() else null
            }
        } catch (e: IOException) {
            diagnostics.event(AREA, "no se pudo bajar la lista de artistas IA: ${e.message}")
            null
        } ?: return
        File(context.filesDir, AI_LIST_FILE).writeText(text)
        prefs.edit().putLong(KEY_LIST_CHECKED, now).apply()
        listedAiArtists = IaReleases.BUILT_IN_AI_ARTISTS + IaReleases.parseAiList(text)
        diagnostics.event(AREA, "lista de artistas IA: ${listedAiArtists.size}")
    }

    private fun readAiList(): Set<String> =
        File(context.filesDir, AI_LIST_FILE).takeIf { it.isFile }?.readText()?.let(IaReleases::parseAiList).orEmpty()

    override fun refresh() {
        val now = System.currentTimeMillis()
        if (lastRefreshMs != 0L && now - lastRefreshMs < GitHubUpdateNotice.RECHECK_MS) return
        lastRefreshMs = now
        scope.launch { fetch() }
    }

    /** Lo publicado más nuevo de cada modelo; vacío si no se pudo preguntar. */
    internal suspend fun fetch(): Map<IaVariant, IaReleases.Published> {
        val request = Request.Builder()
            .url("https://api.github.com/repos/${GitHubUpdateNotice.REPOSITORY}/releases?per_page=$RELEASES_PER_PAGE")
            .header("Accept", "application/vnd.github+json")
            .build()
        val found = try {
            client.newCall(request).await().use { response ->
                if (response.isSuccessful) IaReleases.parse(response.body.string()) else null
            }
        } catch (e: IOException) {
            diagnostics.event(AREA, "no se pudo preguntar por los modelos: ${e.message}")
            null
        } catch (e: JSONException) {
            diagnostics.event(AREA, "lista de modelos ilegible: ${e.message}")
            null
        } ?: return published
        published = found
        _state.update { it.copy(available = found.mapValues { (_, value) -> value.release }) }
        return found
    }

    override fun choose(algorithm: RecommendationAlgorithm) {
        prefs.edit().putString(KEY_ALGORITHM, algorithm.name).apply()
        _state.update { it.copy(algorithm = algorithm) }
        diagnostics.event(AREA, "algoritmo elegido: ${algorithm.name}")
        val variant = IaVariant.entries.firstOrNull { it.algorithm == algorithm } ?: return
        if (installedDir(variant) == null) download(variant)
    }

    override fun download(variant: IaVariant) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (state.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<IaDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(workDataOf(IaDownloadWorker.KEY_VARIANT to variant.key))
            .addTag(TAG_PREFIX + variant.key)
            .build()
        work.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        _state.update { it.copy(download = IaDownload.Waiting(variant)) }
    }

    override fun cancelDownload() {
        val variant = (state.value.download as? IaDownload.Running)?.variant ?: (state.value.download as? IaDownload.Waiting)?.variant
        work.cancelUniqueWork(WORK_NAME)
        _state.update { it.copy(download = IaDownload.Idle) }
        // Lo bajado a medias se borra cuando el trabajo ya paró (al perder el Wi-Fi, en cambio, se conserva y sigue).
        if (variant != null) {
            scope.launch {
                delay(STOP_WAIT_MS)
                partialDir(variant).deleteRecursively()
            }
        }
    }

    override fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
        _state.update { it.copy(wifiOnly = wifiOnly) }
        // Una descarga esperando el Wi-Fi sigue ya con datos (o al revés), sin perder lo bajado.
        when (val download = state.value.download) {
            is IaDownload.Waiting -> download(download.variant)
            is IaDownload.Running -> download(download.variant)
            else -> Unit
        }
    }

    override fun remove(variant: IaVariant) {
        if ((state.value.download as? IaDownload.Running)?.variant == variant) cancelDownload()
        roots().forEach { File(it, variant.key).deleteRecursively() }
        partialDir(variant).deleteRecursively()
        if (state.value.algorithm == variant.algorithm) choose(RecommendationAlgorithm.CURRENT)
        _state.update { it.copy(installedInfo = scanInstalled()) }
        diagnostics.event(AREA, "modelo ${variant.key} borrado")
    }

    override fun activeDir(): File? {
        val variant = IaVariant.entries.firstOrNull { it.algorithm == state.value.algorithm } ?: return null
        return installedDir(variant)
    }

    /** Lo publicado de [variant] para la descarga (pregunta si todavía no se sabía). */
    internal suspend fun published(variant: IaVariant): IaReleases.Published? = published[variant] ?: fetch()[variant]

    /** Donde se baja ahora: la carpeta Surco si hay permiso; si no, la de la app. */
    internal fun targetDir(variant: IaVariant): File = File(roots().first(), variant.key)

    internal fun partialDir(variant: IaVariant): File = File(roots().first(), variant.key + PARTIAL_SUFFIX)

    /** El worker terminó de bajar y comprobar [variant]. */
    internal fun onInstalled(variant: IaVariant, version: Int) {
        diagnostics.event(AREA, "modelo ${variant.key} v$version instalado")
        _state.update { it.copy(installedInfo = scanInstalled()) }
    }

    /** Se eligió "Descargar con modelo ligero" al actualizar: al abrir la versión nueva se elige la IA ligera. */
    fun chooseLightAfterUpdate() {
        prefs.edit().putBoolean(KEY_LIGHT_AFTER_UPDATE, true).commit()
    }

    /** Al abrir la app: lo pedido al actualizar se hace ahora (la descarga espera el Wi-Fi). */
    fun applyAfterUpdate() {
        if (!prefs.getBoolean(KEY_LIGHT_AFTER_UPDATE, false)) return
        prefs.edit().remove(KEY_LIGHT_AFTER_UPDATE).putBoolean(KEY_OFFERED, true).apply()
        choose(RecommendationAlgorithm.IA_LIGHT)
    }

    /** Ofrecer la IA una vez (al abrir la primera versión que la trae) a quien no eligió nada todavía. */
    fun shouldOffer(): Boolean =
        !prefs.getBoolean(KEY_OFFERED, false) && state.value.algorithm == RecommendationAlgorithm.CURRENT && state.value.installed.isEmpty()

    fun markOffered() {
        prefs.edit().putBoolean(KEY_OFFERED, true).apply()
    }

    private fun onWork(info: WorkInfo?) {
        val variant = info?.tags?.firstNotNullOfOrNull { tag -> IaVariant.entries.firstOrNull { TAG_PREFIX + it.key == tag } }
        val download = when {
            info == null || variant == null -> IaDownload.Idle

            info.state == WorkInfo.State.ENQUEUED || info.state == WorkInfo.State.BLOCKED ->
                // Ya lo intentó: espera para reintentar (no es que falte el Wi-Fi).
                IaDownload.Waiting(variant, retrying = info.runAttemptCount > 0)

            info.state == WorkInfo.State.RUNNING -> IaDownload.Running(
                variant,
                info.progress.getLong(IaDownloadWorker.KEY_DONE, 0),
                info.progress.getLong(IaDownloadWorker.KEY_TOTAL, 0),
            )

            info.state == WorkInfo.State.FAILED -> IaDownload.Failed(variant)

            else -> IaDownload.Idle
        }
        val finished = info?.state == WorkInfo.State.SUCCEEDED
        _state.update { it.copy(download = download, installedInfo = if (finished) scanInstalled() else it.installedInfo) }
    }

    /** Dónde puede estar cada modelo: primero la carpeta Surco (también si se copió a mano), luego la de la app. */
    private fun roots(): List<File> = listOfNotNull(
        userData.rootDir?.let { File(it, IA_DIR) },
        File(context.getExternalFilesDir(null) ?: context.filesDir, IA_DIR),
    )

    private fun installedDir(variant: IaVariant): File? =
        roots().map { File(it, variant.key) }.firstOrNull { dir -> IaReleases.REQUIRED.all { File(dir, it).isFile } }

    /**
     * Cada modelo instalado: versión (la del Release, en `release.txt`; 0 si se copió a mano), cuánto ocupa y si está en
     * la carpeta Surco (que Android no suma al peso de la app) o en la de la app.
     */
    private fun scanInstalled(): Map<IaVariant, IaInstalled> = IaVariant.entries.mapNotNull { variant ->
        installedDir(variant)?.let { dir ->
            val version = File(dir, RELEASE_FILE).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
            val inSurco = userData.rootDir?.let { dir.canonicalPath.startsWith(it.canonicalPath) } == true
            val folder = if (inSurco) "${userData.folderName}/$IA_DIR" else null
            variant to IaInstalled(version, dir.listFiles().orEmpty().sumOf { it.length() }, folder)
        }
    }.toMap()

    private fun savedAlgorithm(): RecommendationAlgorithm =
        RecommendationAlgorithm.entries.firstOrNull { it.name == prefs.getString(KEY_ALGORITHM, null) } ?: RecommendationAlgorithm.CURRENT

    internal companion object {
        const val AREA = "ia"
        const val WORK_NAME = "ia_descarga"
        const val RELEASE_FILE = "release.txt"
        const val PARTIAL_SUFFIX = ".parcial"
        private const val TAG_PREFIX = "ia:"
        private const val IA_DIR = "ia"
        private const val PREFS = "ia_modelos"
        private const val KEY_ALGORITHM = "algoritmo"
        private const val KEY_WIFI_ONLY = "solo_wifi"
        private const val KEY_LIGHT_AFTER_UPDATE = "ligero_al_actualizar"
        private const val KEY_OFFERED = "ofrecida"
        private const val RELEASES_PER_PAGE = 50
        private const val STOP_WAIT_MS = 3_000L
        private const val KEY_LIST_CHECKED = "lista_ia_revisada"
        private const val AI_LIST_FILE = "artistas-ia.txt"
        private const val LIST_EVERY_MS = 24 * 60 * 60 * 1000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class IaModelsModule {
    @Binds
    abstract fun bindIaModels(impl: IaModelManager): IaModels
}
