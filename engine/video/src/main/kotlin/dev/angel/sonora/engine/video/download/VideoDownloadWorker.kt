package dev.angel.sonora.engine.video.download

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.Binds
import dagger.Module
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.model.VideoDownloadRequest
import dev.angel.sonora.core.domain.repository.VideoDownloads
import dev.angel.sonora.core.domain.streaming.RangedReply
import dev.angel.sonora.core.domain.streaming.RangedTransfer
import dev.angel.sonora.core.domain.streaming.YouTubeStreamHeaders
import dev.angel.sonora.engine.video.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Descarga un video: baja la imagen y el sonido por trozos (YouTube frena las descargas de un solo pedido), los une
 * en un archivo ([VideoMuxer]) y lo guarda en Películas/Sonora. Corre como servicio en primer plano con su
 * notificación de progreso; al terminar, tocar la notificación abre el video.
 */
@HiltWorker
class VideoDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val client: OkHttpClient,
    private val streamHeaders: YouTubeStreamHeaders,
) : CoroutineWorker(context, params) {

    private val title get() = inputData.getString(KEY_TITLE).orEmpty()

    /** Cada calidad del mismo video es otra descarga: con el mismo nombre, dos a la vez escribían en los mismos archivos. */
    private val name get() = listOfNotNull(inputData.getString(KEY_ID), inputData.getString(KEY_LABEL)).joinToString("-")
    private val notificationId get() = name.hashCode()

    override suspend fun doWork(): Result {
        if (inputData.getString(KEY_ID) == null) return Result.failure()
        val videoUrl = inputData.getString(KEY_VIDEO_URL) ?: return Result.failure()
        val audioUrl = inputData.getString(KEY_AUDIO_URL) ?: return Result.failure()
        val webm = inputData.getBoolean(KEY_WEBM, false)
        val dir = File(applicationContext.cacheDir, "video-downloads").apply { mkdirs() }
        val parts = listOf(File(dir, "$name.video"), File(dir, "$name.audio"))
        val out = File(dir, "$name.${if (webm) "webm" else "mp4"}")
        return try {
            promote(0)
            val sizes = listOf(videoUrl, audioUrl).map { size(it) }
            val total = sizes.sum().coerceAtLeast(1)
            var done = 0L
            listOf(videoUrl, audioUrl).zip(parts).forEach { (url, file) ->
                done += download(url, file) { written -> promote(((done + written) * PERCENT / total).toInt()) }
            }
            promote(JOINING)
            withContext(Dispatchers.IO) { VideoMuxer.mux(parts[0], parts[1], out, webm) }
            // Ya están unidas: con ellas, guardar un video de 2 GB pedía 6 GB libres en vez de 4.
            parts.forEach { it.delete() }
            val uri = withContext(Dispatchers.IO) { publish(out, webm) }
            notifyFinished(uri, webm)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin red, URL vencida o algo raro al unir: se avisa; reintentar con la misma URL casi nunca sirve.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            if (e is IOException && runAttemptCount < MAX_RETRIES) {
                Result.retry()
            } else {
                // Solo cuando ya no se va a intentar: antes decía "falló" y la descarga podía terminar bien después.
                notifyFailed()
                Result.failure()
            }
        } finally {
            (parts + out).forEach { it.delete() }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo(0)

    /** Tamaño total del archivo: un pedido de 1 byte trae "Content-Range: bytes 0-0/<total>". */
    private suspend fun size(url: String): Long = withContext(Dispatchers.IO) {
        client.newCall(request(url).header("Range", "bytes=0-0").build()).execute().use { response ->
            response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: 0L
        }
    }

    private suspend fun download(url: String, file: File, onProgress: suspend (Long) -> Unit): Long = withContext(Dispatchers.IO) {
        var lastReport = 0L
        FileOutputStream(file).use { sink ->
            RangedTransfer(chunkBytes = CHUNK_BYTES).copyTo(
                sink = sink,
                open = { start, end -> openChunk(url, start, end) },
                write = { input, out, offset ->
                    val written = offset + input.copyTo(out)
                    if (written - lastReport >= REPORT_EVERY_BYTES) {
                        lastReport = written
                        onProgress(written)
                    }
                },
            )
        }
    }

    private fun openChunk(url: String, start: Long, end: Long): RangedReply {
        val response = client.newCall(request(url).header("Range", "bytes=$start-$end").build()).execute()
        if (response.code != HTTP_OK && response.code != HTTP_PARTIAL && response.code != HTTP_RANGE_NOT_SATISFIABLE) {
            response.close()
            throw IOException("HTTP ${response.code}")
        }
        return RangedReply(response.code, response.header("Content-Range"), response.body.contentLength(), response.body.byteStream())
    }

    /** Con el agente del cliente de YouTube que firmó la URL: con otro, responde 403. */
    private fun request(url: String): Request.Builder =
        Request.Builder().url(url).apply { streamHeaders.forUrl(url).forEach { (name, value) -> header(name, value) } }

    /** A Películas/Sonora; desde Android 10 por MediaStore (sin permisos), antes directo a la carpeta. */
    private fun publish(file: File, webm: Boolean): Uri? {
        val name = "${safeName(title)}.${if (webm) "webm" else "mp4"}"
        val mime = if (webm) "video/webm" else "video/mp4"
        val resolver = applicationContext.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                ?: throw IOException("No se pudo crear el archivo")
            val written = runCatching {
                checkNotNull(resolver.openOutputStream(uri)).use { output -> file.inputStream().use { it.copyTo(output) } }
            }
            // Sin espacio, por ejemplo: que no quede un video vacío o cortado en la galería.
            if (written.isFailure) resolver.delete(uri, null, null)
            written.getOrThrow()
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), FOLDER).apply { mkdirs() }
        val target = freeName(folder, name)
        try {
            file.copyTo(target)
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        MediaScannerConnection.scanFile(applicationContext, arrayOf(target.path), arrayOf(mime), null)
        return null
    }

    private suspend fun promote(percent: Int) {
        try {
            setForeground(foregroundInfo(percent))
        } catch (
            // Android 12+ no deja abrir un servicio en primer plano desde segundo plano: sigue sin notificación.
            @Suppress("SwallowedException") e: IllegalStateException,
        ) {
            return
        }
    }

    private fun foregroundInfo(percent: Int): ForegroundInfo {
        createChannel()
        val joining = percent == JOINING
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(
                applicationContext.getString(if (joining) R.string.videos_download_joining else R.string.videos_download_running),
            )
            .setProgress(PERCENT.toInt(), percent.coerceIn(0, PERCENT.toInt()), joining || percent == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    @Suppress("MissingPermission") // Sin permiso de notificaciones, Android simplemente no la muestra.
    private fun notifyFinished(uri: Uri?, webm: Boolean) {
        val open = uri?.let {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(it, if (webm) "video/webm" else "video/mp4")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            PendingIntent.getActivity(applicationContext, notificationId, intent, PendingIntent.FLAG_IMMUTABLE)
        }
        notify(R.string.videos_download_done, android.R.drawable.stat_sys_download_done, open)
    }

    private fun notifyFailed() = notify(R.string.videos_download_failed, android.R.drawable.stat_notify_error, null)

    @Suppress("MissingPermission")
    private fun notify(text: Int, icon: Int, open: PendingIntent?) {
        createChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(icon)
            .setContentTitle(title)
            .setContentText(applicationContext.getString(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(notificationId + 1, notification) }
    }

    private fun createChannel() {
        NotificationManagerCompat.from(applicationContext).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(applicationContext.getString(R.string.videos_download_channel))
                .build(),
        )
    }

    internal companion object {
        const val KEY_ID = "id"
        const val KEY_LABEL = "label"
        const val KEY_TITLE = "title"
        const val KEY_VIDEO_URL = "video"
        const val KEY_AUDIO_URL = "audio"
        const val KEY_WEBM = "webm"
        private const val CHANNEL_ID = "video_downloads"
        private const val FOLDER = "Surco"
        private const val CHUNK_BYTES = 4L * 1024 * 1024
        private const val REPORT_EVERY_BYTES = 1L * 1024 * 1024
        private const val PERCENT = 100L
        private const val JOINING = -1
        private const val MAX_RETRIES = 2
        private const val HTTP_OK = 200
        private const val HTTP_PARTIAL = 206
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416

        /** Sin caracteres que los sistemas de archivos no aceptan, ni de control, ni puntos al inicio (".." u ocultos). */
        fun safeName(title: String): String =
            title.replace(UNSAFE_NAME, " ").trim().trimStart('.').trim().take(MAX_NAME).ifBlank { "video" }

        /** Otro video con el mismo título no se pisa: "nombre (1).mp4", como hace Android 10 y posteriores. */
        fun freeName(folder: File, name: String): File {
            val base = name.substringBeforeLast('.')
            val extension = name.substringAfterLast('.')
            return generateSequence(1) { it + 1 }.map { File(folder, "$base ($it).$extension") }
                .let { others -> sequenceOf(File(folder, name)) + others }
                .first { !it.exists() }
        }

        private val UNSAFE_NAME = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")

        private const val MAX_NAME = 120
    }
}

/** Encola la descarga (una por video y calidad); espera a que haya red. */
class WorkManagerVideoDownloads @Inject constructor(@ApplicationContext private val context: Context) : VideoDownloads {
    override fun enqueue(request: VideoDownloadRequest) {
        val webm = request.video.codec.startsWith("vp")
        val work = OneTimeWorkRequestBuilder<VideoDownloadWorker>()
            .setInputData(
                workDataOf(
                    VideoDownloadWorker.KEY_ID to request.id,
                    VideoDownloadWorker.KEY_LABEL to request.video.label,
                    VideoDownloadWorker.KEY_TITLE to request.title,
                    VideoDownloadWorker.KEY_VIDEO_URL to request.video.url,
                    VideoDownloadWorker.KEY_AUDIO_URL to request.audio.url,
                    VideoDownloadWorker.KEY_WEBM to webm,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("video-${request.id}-${request.video.label}", ExistingWorkPolicy.KEEP, work)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class VideoDownloadModule {
    @Binds
    abstract fun bindVideoDownloads(impl: WorkManagerVideoDownloads): VideoDownloads
}
