package dev.angel.sonora.update

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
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
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.files.writeSafely
import dev.angel.sonora.core.domain.recommendation.IaDownload
import dev.angel.sonora.core.domain.recommendation.IaInstalled
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.IaRarity
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.engine.recommender.ia.IaModelKeys
import dev.angel.sonora.engine.streaming.net.await
import dev.angel.sonora.engine.streaming.net.limitedText
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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
    private val keys: IaModelKeys,
) : IaModels {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = backgroundScope(Dispatchers.IO)
    private val work by lazy { WorkManager.getInstance(context) }

    private val _state = MutableStateFlow(
        IaModelsState(
            algorithm = savedAlgorithm(),
            installedInfo = scanInstalled(),
            wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, true),
            rarity = IaRarity.entries.firstOrNull { it.name == prefs.getString(KEY_RARITY, null) } ?: IaRarity.NORMAL,
        ),
    )
    override val state: StateFlow<IaModelsState> = _state.asStateFlow()

    @Volatile private var published: Map<IaVariant, IaReleases.Published> = emptyMap()

    @Volatile private var lastRefreshMs = 0L

    /** Los confirmados que trae la app más la última lista publicada que se bajó. */
    @Volatile private var listedAiArtists: Set<String> = IaReleases.BUILT_IN_AI_ARTISTS

    init {
        // Con una actualización de los dos modelos hay una cadena: cuenta la que corre (o la siguiente que espera).
        scope.launch { work.getWorkInfosForUniqueWorkFlow(WORK_NAME).keepTrying().collect { infos -> onWork(current(infos)) } }
        scope.launch {
            listedAiArtists = IaReleases.BUILT_IN_AI_ARTISTS + readAiList()
            refreshAiList()
        }
        scope.launch { cleanLeftovers() }
        // La llave del modelo elegido (ADR 0039), para mostrarla en Ajustes.
        scope.launch { keys.status.collect { key -> _state.update { it.copy(key = key) } } }
        refreshKey()
    }

    /** Lo que se sabe de la llave del modelo elegido, sin preguntar al portero. */
    private fun refreshKey() {
        scope.launch { keys.refresh(activeDir()) }
    }

    override fun aiArtists(): Set<String> = listedAiArtists

    /** Una vez al día: la lista publicada de artistas de música hecha con IA (unos KB; sin ella sigue la guardada). */
    internal suspend fun refreshAiList() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LIST_CHECKED, 0) < LIST_EVERY_MS) return
        val text = try {
            client.newCall(Request.Builder().url(IaReleases.AI_LIST_URL).build()).await().use { response ->
                // Una página ("<html>…", el portal de un Wi-Fi público) no es la lista: borraría la buena.
                if (response.isSuccessful) response.limitedText().takeUnless { it.trimStart().startsWith("<") } else null
            }?.also { File(context.filesDir, AI_LIST_FILE).writeSafely(it) }
        } catch (e: IOException) {
            Faults.note(ErrorCode.IA_CATALOG, e, "lista de artistas")
            null
        } ?: return
        prefs.edit { putLong(KEY_LIST_CHECKED, now) }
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
        val found = try {
            ReleasePages.fetch(client)?.let(IaReleases::parse)
        } catch (e: IOException) {
            Faults.note(ErrorCode.IA_CATALOG, e)
            null
        } catch (e: JSONException) {
            Faults.note(ErrorCode.IA_CATALOG, e)
            null
        } ?: return published
        published = found
        _state.update { it.copy(available = found.mapValues { (_, value) -> value.release }) }
        return found
    }

    override fun choose(algorithm: RecommendationAlgorithm) {
        prefs.edit { putString(KEY_ALGORITHM, algorithm.name) }
        _state.update { it.copy(algorithm = algorithm) }
        refreshKey()
        diagnostics.event(AREA, "algoritmo elegido: ${algorithm.name}")
        val variant = IaVariant.entries.firstOrNull { it.algorithm == algorithm } ?: return
        if (installedDir(variant) == null) download(variant)
    }

    override fun download(variant: IaVariant) {
        work.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request(variant))
        _state.update { it.copy(download = IaDownload.Waiting(variant)) }
    }

    private fun request(variant: IaVariant) = OneTimeWorkRequestBuilder<IaDownloadWorker>()
        .setConstraints(
            Constraints.Builder()
                .setRequiredNetworkType(if (state.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresStorageNotLow(true)
                .build(),
        )
        .setInputData(workDataOf(IaDownloadWorker.KEY_VARIANT to variant.key))
        .addTag(TAG_PREFIX + variant.key)
        .build()

    /** Al abrir la app: [checkForUpdates] en segundo plano. */
    fun autoUpdate() {
        scope.launch { checkForUpdates() }
    }

    /**
     * La IA se actualiza sola (pedido del dueño, 10/12), junto con la revisión de versiones de la app (al abrirla y una
     * vez al día): cada modelo que ya está en el teléfono y tiene versión nueva se baja en segundo plano (con Wi-Fi si así
     * se eligió), uno tras otro si son los dos. El anterior sigue funcionando hasta que el nuevo está completo y
     * comprobado. Sin ningún modelo no se baja nada: el primero se elige en Ajustes.
     */
    internal suspend fun checkForUpdates() {
        val installed = scanInstalled().mapValues { it.value.version }
        if (installed.isEmpty()) return
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_AUTO_CHECKED, 0) < AUTO_EVERY_MS) return
        val found = fetch()
        if (found.isEmpty()) return
        prefs.edit { putLong(KEY_AUTO_CHECKED, now) }
        val pending = IaReleases.updatesFor(installed, found.mapValues { it.value.release.version })
        // Si ya se baja algo (lo pidió el usuario), no se interrumpe: se revisa otra vez la próxima.
        val busy = state.value.download is IaDownload.Running || state.value.download is IaDownload.Waiting
        if (pending.isEmpty() || busy) return
        val requests = pending.map(::request)
        enqueueChain(requests)
        _state.update { it.copy(download = IaDownload.Waiting(pending.first())) }
        diagnostics.event(AREA, "actualización automática: ${pending.joinToString { "${it.key} v${found.getValue(it).release.version}" }}")
    }

    /** Uno tras otro (no a la vez: cada modelo pesa 0.6–1.5 GB). Lint no ve el `enqueue` tras el `fold`. */
    @SuppressLint("EnqueueWork")
    private fun enqueueChain(requests: List<androidx.work.OneTimeWorkRequest>) {
        requests.drop(1).fold(work.beginUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, requests.first())) { chain, next ->
            chain.then(next)
        }
            .enqueue()
    }

    /**
     * Lo que queda de descargas que no terminaron (cada modelo pesa 0.6–1.5 GB): una carpeta `.parcial` sin descarga
     * pendiente que la siga, o un `.viejo` de una actualización cortada (si el modelo nuevo no llegó a su lugar, el viejo
     * vuelve). Se mira al abrir la app.
     */
    private suspend fun cleanLeftovers() {
        val pending = work.getWorkInfosForUniqueWorkFlow(WORK_NAME).first().any { !it.state.isFinished }
        var freed = 0L
        roots().forEach { root ->
            IaVariant.entries.forEach { variant ->
                val target = File(root, variant.key)
                val old = File(root, variant.key + OLD_SUFFIX)
                if (old.isDirectory) {
                    if (!target.exists()) old.renameTo(target) else freed += sizeOf(old).also { old.deleteRecursively() }
                }
                val partial = File(root, variant.key + PARTIAL_SUFFIX)
                if (partial.isDirectory && !pending) freed += sizeOf(partial).also { partial.deleteRecursively() }
            }
        }
        if (freed > 0) {
            diagnostics.event(AREA, "restos de descargas de la IA borrados: ${freed / BYTES_PER_MB} MB")
            _state.update { it.copy(installedInfo = scanInstalled()) }
        }
    }

    private fun sizeOf(dir: File): Long = dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** La descarga que cuenta de la cadena: la que corre, si no la que espera, si no la última. */
    private fun current(infos: List<WorkInfo>): WorkInfo? = infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
        ?: infos.firstOrNull { !it.state.isFinished }
        ?: infos.lastOrNull()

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

    override fun setRarity(rarity: IaRarity) {
        prefs.edit { putString(KEY_RARITY, rarity.name) }
        _state.update { it.copy(rarity = rarity) }
        diagnostics.event(AREA, "rareza: ${rarity.name}")
    }

    override fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit { putBoolean(KEY_WIFI_ONLY, wifiOnly) }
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
        refreshKey()
    }

    /**
     * Se eligió "Descargar con modelo ligero" al actualizar: al abrir la versión nueva se elige la IA ligera. `commit`
     * a propósito: enseguida empieza la instalación y Android cierra la app; con `apply` podía no llegar a guardarse.
     */
    @SuppressLint("ApplySharedPref")
    fun chooseLightAfterUpdate() {
        prefs.edit(commit = true) { putBoolean(KEY_LIGHT_AFTER_UPDATE, true) }
    }

    /** Al abrir la app: lo pedido al actualizar se hace ahora (la descarga espera el Wi-Fi). */
    fun applyAfterUpdate() {
        if (!prefs.getBoolean(KEY_LIGHT_AFTER_UPDATE, false)) return
        prefs.edit { remove(KEY_LIGHT_AFTER_UPDATE).putBoolean(KEY_OFFERED, true) }
        choose(RecommendationAlgorithm.IA_LIGHT)
    }

    /** Ofrecer la IA una vez (al abrir la primera versión que la trae) a quien no eligió nada todavía. */
    fun shouldOffer(): Boolean =
        !prefs.getBoolean(KEY_OFFERED, false) && state.value.algorithm == RecommendationAlgorithm.CURRENT && state.value.installed.isEmpty()

    fun markOffered() {
        prefs.edit { putBoolean(KEY_OFFERED, true) }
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
            val inSurco = userData.rootDir?.let { dir.startsWith(it) } == true
            val folder = if (inSurco) "${userData.folderName}/$IA_DIR" else null
            variant to IaInstalled(versionIn(dir), dir.listFiles().orEmpty().sumOf { it.length() }, folder)
        }
    }.toMap()

    /** Se pregunta al abrir la app: si la memoria del teléfono no deja leerla, cuenta como copiado a mano en vez de cerrarla. */
    private fun versionIn(dir: File): Int = try {
        File(dir, RELEASE_FILE).takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
    } catch (e: IOException) {
        Faults.note(ErrorCode.IA_CATALOG, e)
        0
    }

    private fun savedAlgorithm(): RecommendationAlgorithm =
        RecommendationAlgorithm.entries.firstOrNull { it.name == prefs.getString(KEY_ALGORITHM, null) } ?: RecommendationAlgorithm.CURRENT

    internal companion object {
        const val AREA = "ia"
        const val WORK_NAME = "ia_descarga"
        const val RELEASE_FILE = "release.txt"
        const val PARTIAL_SUFFIX = ".parcial"
        const val OLD_SUFFIX = ".viejo"
        private const val BYTES_PER_MB = 1024L * 1024L
        private const val TAG_PREFIX = "ia:"
        private const val IA_DIR = "ia"
        private const val PREFS = "ia_modelos"
        private const val KEY_ALGORITHM = "algoritmo"
        private const val KEY_WIFI_ONLY = "solo_wifi"
        private const val KEY_RARITY = "rareza"
        private const val KEY_LIGHT_AFTER_UPDATE = "ligero_al_actualizar"
        private const val KEY_OFFERED = "ofrecida"
        private const val STOP_WAIT_MS = 3_000L
        private const val KEY_LIST_CHECKED = "lista_ia_revisada"
        private const val KEY_AUTO_CHECKED = "actualizacion_revisada"

        /** Como mucho una revisión automática de modelos cada 6 horas (al abrir la app varias veces no se repite). */
        private const val AUTO_EVERY_MS = 6 * 60 * 60 * 1000L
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
