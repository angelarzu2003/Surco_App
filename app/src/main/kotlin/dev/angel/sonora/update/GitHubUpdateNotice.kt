package dev.angel.sonora.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.edit
import androidx.core.net.toUri
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateNotice
import dev.angel.sonora.core.domain.repository.UpdateProgress
import dev.angel.sonora.engine.streaming.net.await
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Versiones nuevas de Sonora: se publican como "Release" con su APK en el repositorio público `sonora-releases` (el
 * código sigue privado; ver `tools/publicar.sh`). Se revisa al abrir la app y una vez al día ([UpdateCheckWorker],
 * con notificación). "Actualizar" descarga el APK y abre el instalador de Android.
 */
@Singleton
class GitHubUpdateNotice @Inject constructor(@ApplicationContext private val context: Context, private val client: OkHttpClient) :
    UpdateNotice {

    private val _available = MutableStateFlow<AppUpdate?>(null)
    override val available: StateFlow<AppUpdate?> = _available.asStateFlow()

    private val _progress = MutableStateFlow<UpdateProgress>(UpdateProgress.Idle)
    override val progress: StateFlow<UpdateProgress> = _progress.asStateFlow()

    private val scope = backgroundScope(Dispatchers.IO)

    @Volatile private var lastCheckMs = 0L
    private var installJob: Job? = null

    /**
     * Al abrir la app y cada vez que vuelve al frente (aunque estuviera en segundo plano horas), como mucho una vez cada
     * [RECHECK_MS]: GitHub permite ~60 consultas por hora sin cuenta. Sin red no se borra un aviso que ya estaba.
     */
    override fun check() {
        UpdateCheckWorker.schedule(context)
        val now = System.currentTimeMillis()
        if (lastCheckMs != 0L && now - lastCheckMs < RECHECK_MS) return
        lastCheckMs = now
        scope.launch { newer() }
    }

    /**
     * La versión más nueva publicada para este teléfono, con las novedades de todas las que se saltó; null si no hay,
     * o si no se pudo preguntar.
     */
    suspend fun newer(): AppUpdate? = try {
        // Surco Exp es otra app: lo publicado es de la estable y no se puede instalar encima (se bajaba y fallaba).
        published().takeUnless { BuildConfig.APPLICATION_ID.endsWith(EXPERIMENTAL) }
            ?.let { pending(it, BuildConfig.VERSION_NAME, rolloutBucket()) }
            ?.also { _available.value = it }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Sin red o GitHub caído: no hay nada que avisar.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.UPDATE_CHECK, e)
        null
    }

    override fun install() {
        if (installJob?.isActive == true) return
        installJob = scope.launch {
            val update = available.value ?: newer() ?: return@launch
            val apkUrl = update.apkUrl?.takeIf(::isOfficialApk) ?: return@launch openPage(update.url)
            try {
                val apk = download(apkUrl, update.version)
                try {
                    ApkTrust.check(context, apk)
                } catch (e: IOException) {
                    apk.delete()
                    throw e
                }
                openInstaller(apk)
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Sin red o el archivo se cortó: se avisa y se puede volver a tocar Actualizar.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.UPDATE_INSTALL, e)
                _progress.value = UpdateProgress.Failed
            }
        }
    }

    /** Número fijo de este teléfono (0–99), elegido al azar una vez: decide si entra en una publicación gradual. */
    private fun rolloutBucket(): Int {
        val prefs = context.getSharedPreferences(ROLLOUT_PREFS, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_BUCKET, -1).takeIf { it >= 0 }
            ?: kotlin.random.Random.nextInt(PERCENT).also { prefs.edit { putInt(KEY_BUCKET, it) } }
    }

    /** Sin límite total (con internet lento el APK tarda minutos); solo se corta si deja de llegar. */
    private val downloadClient: OkHttpClient by lazy { withoutTotalLimit(client) }

    /** Las versiones publicadas (todas las páginas: ver [ReleasePages]). */
    private suspend fun published(): List<AppUpdate>? = ReleasePages.fetch(client)?.let(::parseReleases)

    /** Se baja una sola vez por versión: si ya está completo (p. ej. faltaba el permiso), se usa el mismo. */
    private suspend fun download(url: String, version: String): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
        val apk = File(dir, "Surco-$version.apk")
        val done = File(dir, "Surco-$version.ok")
        if (apk.exists() && done.exists()) return@withContext apk
        dir.listFiles()?.forEach { it.delete() }
        _progress.value = UpdateProgress.Downloading(0)
        downloadClient.newCall(Request.Builder().url(url).build()).await().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val total = response.body.contentLength()
            response.body.byteStream().use { input ->
                apk.outputStream().use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var written = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) _progress.value = UpdateProgress.Downloading((written * PERCENT / total).toInt())
                    }
                }
            }
        }
        done.createNewFile()
        apk
    }

    /**
     * Android pide una vez permitir que Sonora instale apps: se abre ese ajuste y, al volver, se toca Actualizar de
     * nuevo (el APK ya está bajado).
     */
    private fun openInstaller(apk: File) {
        // Desde Android 8 (el mínimo de la app) hace falta este permiso.
        if (!context.packageManager.canRequestPackageInstalls()) {
            _progress.value = UpdateProgress.NeedsPermission
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            context.startActivity(settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        _progress.value = UpdateProgress.Installing
        SelfInstaller.install(context, apk)
    }

    /** Android no pudo instalarla (espacio, archivo dañado o se canceló su pregunta): el cuadro lo dice y se puede reintentar. */
    fun onInstallFailed(@Suppress("UNUSED_PARAMETER") status: Int) {
        _progress.value = UpdateProgress.Failed
    }

    private fun openPage(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            // Teléfono sin navegador.
            Faults.note(ErrorCode.UPDATE_INSTALL, e)
            _progress.value = UpdateProgress.Failed
        }
    }

    internal companion object {
        /** Entre una consulta y otra al volver a la app. */
        const val RECHECK_MS = 20 * 60 * 1000L

        const val REPOSITORY = "angelarzu2003/sonora-releases"
        private const val EXPERIMENTAL = ".experimental"
        private const val UPDATES_DIR = "updates"
        private const val BUFFER_BYTES = 64 * 1024
        private const val PERCENT = 100

        /** La lista de Releases: solo las versiones (no los pre-release "-instalar" que guardan el APK ni borradores). */
        fun parseReleases(json: String): List<AppUpdate> = parseReleases(listOf(json))

        /** Lo mismo con varias páginas de la lista juntas. */
        fun parseReleases(pages: List<String>): List<AppUpdate> = ReleasePages.releases(pages)
            .filterNot { it.optBoolean("draft") || it.optBoolean("prerelease") }
            .map(::parseRelease)

        /**
         * Lo que se ofrece: la versión más nueva que le toca a este teléfono ([bucket] contra su rollout). Si se juntaron
         * varias sin instalar (p. ej. de 2.0.14 a 2.0.22), se instala solo la más nueva y el cuadro muestra las
         * novedades de todas, de la más nueva a la más vieja. Es obligatoria si cualquiera de ellas lo era.
         */
        fun pending(releases: List<AppUpdate>, installed: String, bucket: Int): AppUpdate? {
            val skipped = releases.filter { isNewer(it.version, installed) }.sortedWith(NEWEST_FIRST)
            val target = skipped.firstOrNull { it.required || bucket < it.rolloutPercent } ?: return null
            val included = skipped.filterNot { isNewer(it.version, target.version) }
            if (included.size == 1) return target
            val notes = included.joinToString("\n\n") { release ->
                val body = release.notes.substringBefore(UpdateNotes.PAGE_ONLY).trim()
                // Cada bloque con su versión, aunque sus notas no la digan.
                if (release.version in UpdateNotes.forDialog(body)) body else "Surco ${release.version}\n\n$body"
            }
            return target.copy(notes = "$notes\n\n${UpdateNotes.PAGE_ONLY}", required = included.any { it.required })
        }

        private val NEWEST_FIRST = Comparator<AppUpdate> { a, b ->
            when {
                isNewer(a.version, b.version) -> -1
                isNewer(b.version, a.version) -> 1
                else -> 0
            }
        }

        /** El Release de GitHub: versión (sin la "v" de la etiqueta), página, notas y el primer APK adjunto. */
        fun parseRelease(json: String): AppUpdate = parseRelease(JSONObject(json))

        private fun parseRelease(release: JSONObject): AppUpdate {
            val notes = release.optString("body")
            val attached = release.optJSONArray("assets")?.let { assets ->
                (0 until assets.length())
                    .map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk") }
                    ?.optString("browser_download_url")
                    ?.takeIf { it.isNotBlank() }
            }
            return AppUpdate(
                version = release.getString("tag_name").removePrefix("v"),
                url = release.getString("html_url"),
                notes = notes,
                // Desde 1.8.1 el APK va enlazado en las notas y no adjunto: así la 1.7.1 (otra firma) abre la página con
                // los pasos en vez de bajar algo que Android rechazaría. Solo vale un enlace a este mismo repositorio.
                apkUrl = attached ?: LINKED_APK.find(notes)?.value,
                rolloutPercent = ROLLOUT.find(notes)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, PERCENT) ?: PERCENT,
                required = MINIMUM.find(notes)?.groupValues?.get(1)?.let { isNewer(it, BuildConfig.VERSION_NAME) } == true,
            )
        }

        /** En las notas, invisibles en la página: `<!-- rollout: 10 -->` y `<!-- minima: 1.8.6 -->`. */
        private val ROLLOUT = Regex("""<!--\s*rollout:\s*(\d+)\s*-->""")
        private val MINIMUM = Regex("""<!--\s*minima:\s*([\d.]+)\s*-->""")
        private const val ROLLOUT_PREFS = "updates_rollout"
        private const val KEY_BUCKET = "bucket"

        private val LINKED_APK = Regex("""https://github\.com/${Regex.escape(REPOSITORY)}/releases/download/[\w.-]+/[\w.-]+\.apk""")

        fun withoutTotalLimit(client: OkHttpClient): OkHttpClient = client.newBuilder()
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .readTimeout(DOWNLOAD_STALL_SECONDS, TimeUnit.SECONDS)
            .build()

        private const val DOWNLOAD_STALL_SECONDS = 30L

        /** Solo se instala lo adjunto a un Release de este repositorio; otra dirección abre la página, sin instalar. */
        fun isOfficialApk(url: String): Boolean = url.startsWith("https://github.com/$REPOSITORY/releases/download/")

        /** "1.3.0" contra "1.2.1-exp": se comparan los números, sin el sufijo. */
        fun isNewer(candidate: String, installed: String): Boolean {
            fun parts(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(installed)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {
    @Binds
    abstract fun bindUpdateNotice(impl: GitHubUpdateNotice): UpdateNotice
}
