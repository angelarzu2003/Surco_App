package dev.angel.sonora.engine.video.download

import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.net.toUri
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.repository.DownloadedVideos
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Los videos de Películas/Surco que bajó esta app. Sin permisos, Android solo deja ver y borrar los propios: los que
 * bajó la otra versión de Surco, o esta antes de reinstalarla, siguen en el teléfono pero no salen aquí.
 */
class MediaStoreDownloadedVideos @Inject constructor(@ApplicationContext private val context: Context) : DownloadedVideos {

    private val collection: Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

    /** Se vuelve a leer al terminar una descarga o al borrar uno (también desde la galería). */
    override fun observe(): Flow<List<DownloadedVideo>> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        context.contentResolver.registerContentObserver(collection, true, observer)
        trySendBlocking(Unit)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }.conflate().map { read() }.flowOn(Dispatchers.IO)

    override suspend fun delete(video: DownloadedVideo): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(video.uri.toUri(), null, null) > 0
        } catch (e: SecurityException) {
            Faults.note(ErrorCode.VIDEO_FILES, e)
            false
        }
    }

    private fun read(): List<DownloadedVideo> {
        val (column, pattern) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.RELATIVE_PATH to "${Environment.DIRECTORY_MOVIES}/$FOLDER/%"
        } else {
            @Suppress("DEPRECATION")
            val movies = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            MediaStore.Video.Media.DATA to "${File(movies, FOLDER).path}/%"
        }
        val rows = try {
            context.contentResolver.query(collection, COLUMNS, "$column LIKE ?", arrayOf(pattern), ORDER)
        } catch (e: SecurityException) {
            // Android 9 o menos sin permiso de archivos.
            Faults.note(ErrorCode.VIDEO_FILES, e)
            null
        } catch (e: IllegalArgumentException) {
            // Recién encendido el teléfono, el almacenamiento aún no está montado.
            Faults.note(ErrorCode.VIDEO_FILES, e)
            null
        }
        return rows?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        DownloadedVideo(
                            uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                            title = cursor.getString(1).orEmpty().substringBeforeLast('.'),
                            durationMs = cursor.getLong(2),
                            sizeBytes = cursor.getLong(SIZE_COLUMN),
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    private companion object {
        const val FOLDER = "Surco"
        const val SIZE_COLUMN = 3
        val COLUMNS = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
        )
        const val ORDER = "${MediaStore.Video.Media.DATE_ADDED} DESC"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DownloadedVideosModule {
    @Binds
    abstract fun downloadedVideos(impl: MediaStoreDownloadedVideos): DownloadedVideos
}
