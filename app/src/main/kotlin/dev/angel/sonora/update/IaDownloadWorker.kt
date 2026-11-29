package dev.angel.sonora.update

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.StatFs
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.engine.streaming.net.await
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Baja un modelo de IA (cientos de MB): archivo por archivo a `<modelo>.parcial/`, siguiendo donde se quedó si se cortó
 * (`Range`), comprueba el `sha256` de cada uno contra el manifiesto y solo entonces cambia la carpeta de golpe. Mientras
 * tanto se sigue usando lo que había (el modelo anterior o el algoritmo de siempre).
 */
@HiltWorker
class IaDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val models: IaModelManager,
    private val client: OkHttpClient,
    private val diagnostics: Diagnostics,
) : CoroutineWorker(context, params) {

    private val requested = IaVariant.entries.firstOrNull { it.key == inputData.getString(KEY_VARIANT) }

    /** Sin límite total (son minutos); solo se corta si deja de llegar. */
    private val downloadClient by lazy { GitHubUpdateNotice.withoutTotalLimit(client) }

    private var lastReport = 0L

    override suspend fun doWork(): Result {
        val variant = requested ?: return Result.failure()
        val published = models.published(variant) ?: return retryOrFail("no se encontró el modelo publicado")
        val partial = models.partialDir(variant).apply { mkdirs() }
        val total = published.assets.sumOf { it.bytes }
        if (!hasRoom(partial, total)) {
            diagnostics.event(IaModelManager.AREA, "sin espacio para el modelo ${variant.key} (${total / MB} MB)")
            return Result.failure()
        }
        promote(0)
        return try {
            var done = 0L
            for (asset in published.assets) {
                fetch(asset, File(partial, asset.name), done, total)
                done += asset.bytes
            }
            install(variant, published, partial)
        } catch (e: IOException) {
            retryOrFail("descarga del modelo ${variant.key}: ${e.message}")
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0)

    /** Un archivo, siguiendo desde lo que ya está; si el servidor no acepta `Range`, desde cero. */
    private suspend fun fetch(asset: IaReleases.Asset, file: File, before: Long, total: Long) = withContext(Dispatchers.IO) {
        val have = file.length().takeIf { file.isFile } ?: 0L
        if (have == asset.bytes) return@withContext
        val request = Request.Builder().url(asset.url).apply { if (have in 1 until asset.bytes) header("Range", "bytes=$have-") }.build()
        downloadClient.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val append = response.code == HTTP_PARTIAL
            var written = if (append) have else 0L
            response.body.byteStream().use { input ->
                FileOutputStream(file, append).use { output ->
                    val buffer = ByteArray(BUFFER_BYTES)
                    var read = input.read(buffer)
                    while (read >= 0) {
                        currentCoroutineContext().ensureActive()
                        output.write(buffer, 0, read)
                        written += read
                        report(before + written, total)
                        read = input.read(buffer)
                    }
                }
            }
            if (written != asset.bytes) throw IOException("${asset.name}: llegaron $written de ${asset.bytes} bytes")
        }
    }

    /** Comprueba cada archivo y cambia la carpeta de una vez (la vieja se borra después). */
    private fun install(variant: IaVariant, published: IaReleases.Published, partial: File): Result {
        val manifest = File(partial, MANIFEST).readText()
        val sums = IaReleases.checksums(manifest)
        // El manifiesto no trae su propia suma: se comprueba todo lo demás que se bajó (los obligatorios siempre).
        val checked = (IaReleases.REQUIRED + published.assets.map { it.name }).distinct() - MANIFEST
        val bad = checked.filterNot { name -> sums[name] != null && sha256(File(partial, name)) == sums[name] }
        if (bad.isNotEmpty()) {
            bad.forEach { File(partial, it).delete() }
            return retryOrFail("sha256 distinto en ${bad.joinToString()}")
        }
        File(partial, IaModelManager.RELEASE_FILE).writeText(published.release.version.toString())
        val target = models.targetDir(variant)
        val old = File(target.parentFile, target.name + OLD_SUFFIX)
        old.deleteRecursively()
        if (target.exists() && !target.renameTo(old)) return retryOrFail("no se pudo apartar el modelo anterior")
        if (!partial.renameTo(target)) {
            old.renameTo(target)
            return retryOrFail("no se pudo guardar el modelo")
        }
        old.deleteRecursively()
        // Ya se comprobaron las sumas: la IA no las vuelve a calcular (lo leería de nuevo, más de 1 GB en el completo).
        IaReleases.manifestVersion(manifest)?.let { version ->
            applicationContext.getSharedPreferences(SCORER_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("verificado:${target.name}:$version", true).apply()
        }
        models.onInstalled(variant, published.release.version)
        return Result.success()
    }

    private fun retryOrFail(reason: String): Result {
        diagnostics.event(IaModelManager.AREA, reason)
        return if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()
    }

    /** El modelo cabe con margen (contando lo ya bajado de antes). */
    private fun hasRoom(dir: File, total: Long): Boolean {
        val already = dir.listFiles().orEmpty().sumOf { it.length() }
        return StatFs(dir.path).availableBytes > total - already + SPARE_BYTES
    }

    private suspend fun report(done: Long, total: Long) {
        val now = System.currentTimeMillis()
        if (now - lastReport < REPORT_MS) return
        lastReport = now
        setProgress(workDataOf(KEY_DONE to done, KEY_TOTAL to total))
        promote(if (total > 0) (done * PERCENT / total).toInt() else 0)
    }

    private suspend fun promote(percent: Int) {
        try {
            setForeground(foregroundInfo(percent))
        } catch (e: IllegalStateException) {
            // Android 12+ no deja abrir un servicio en primer plano desde segundo plano: sigue sin notificación.
            if (percent == 0) diagnostics.event(IaModelManager.AREA, "descarga sin notificación: ${e.message}")
        }
    }

    private fun foregroundInfo(percent: Int): ForegroundInfo {
        val manager = NotificationManagerCompat.from(applicationContext)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(applicationContext.getString(R.string.ia_download_channel))
                .build(),
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.ia_download_title))
            .setContentText(applicationContext.getString(R.string.ia_download_running, percent))
            .setProgress(PERCENT, percent.coerceIn(0, PERCENT), percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun sha256(file: File): String? = if (!file.isFile) {
        null
    } else {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            var read = input.read(buffer)
            while (read >= 0) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal companion object {
        const val KEY_VARIANT = "modelo"
        const val KEY_DONE = "hecho"
        const val KEY_TOTAL = "total"
        private const val MANIFEST = "manifiesto.json"
        private const val OLD_SUFFIX = ".viejo"

        /** Las preferencias de la IA del recomendador (`LiteRtIaScorer`), donde guarda qué versión ya se comprobó. */
        private const val SCORER_PREFS = "ia"
        private const val CHANNEL_ID = "ia_descarga"
        private const val NOTIFICATION_ID = 7_351
        private const val HTTP_PARTIAL = 206
        private const val BUFFER_BYTES = 256 * 1024
        private const val PERCENT = 100
        private const val REPORT_MS = 1_000L
        private const val MAX_ATTEMPTS = 5
        private const val MB = 1_000_000L

        /** Lo que se deja libre además del modelo. */
        private const val SPARE_BYTES = 200 * MB
    }
}
