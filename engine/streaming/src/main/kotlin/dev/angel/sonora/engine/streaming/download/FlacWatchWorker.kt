package dev.angel.sonora.engine.streaming.download

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.streaming.FlacWatch
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.WatchedSong
import dev.angel.sonora.engine.streaming.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Las canciones por las que se pidió aviso, de la que hace más que no se busca a la más reciente. */
@Singleton
class FlacWatchStore @Inject constructor(@ApplicationContext private val context: Context) : FlacWatch {
    private val lock = Mutex()
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override suspend fun isWatching(song: WatchedSong): Boolean = song in songs()

    override suspend fun setWatching(song: WatchedSong, watching: Boolean) {
        val left = edit { list -> if (watching) (list - song + song).takeLast(MAX_SONGS) else list - song }
        FlacWatchWorker.schedule(context, active = left.isNotEmpty())
    }

    suspend fun songs(): List<WatchedSong> = withContext(Dispatchers.IO) { lock.withLock { read() } }

    /** Ya se buscó y sigue sin salir: al final de la fila. */
    suspend fun checked(song: WatchedSong) {
        edit { list -> if (song in list) list - song + song else list }
    }

    private suspend fun edit(change: (List<WatchedSong>) -> List<WatchedSong>): List<WatchedSong> = withContext(Dispatchers.IO) {
        lock.withLock {
            val next = change(read())
            val saved = next.map { Saved(it.title, it.artist, it.durationMs) }
            prefs.edit().putString(KEY, Json.encodeToString(saved)).apply()
            next
        }
    }

    private fun read(): List<WatchedSong> = runCatching {
        Json.decodeFromString<List<Saved>>(prefs.getString(KEY, null) ?: "[]").map { WatchedSong(it.title, it.artist, it.durationMs) }
    }.getOrDefault(emptyList())

    @Serializable
    private data class Saved(val title: String, val artist: String, val durationMs: Long)

    private companion object {
        const val PREFS = "flac-avisos"
        const val KEY = "canciones"
        const val MAX_SONGS = 50
    }
}

/** Cada pocos días busca otra vez en FLAC las canciones de [FlacWatchStore]; si una aparece, avisa. No descarga nada sola. */
@HiltWorker
class FlacWatchWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val store: FlacWatchStore,
    private val finder: QualityOptionsFinder,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // Sin permiso de avisos no serviría de nada encontrarla: se queda esperando.
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) return Result.success()
        for (song in store.songs().take(MAX_PER_RUN)) {
            val found = try {
                finder.findFlac(song.title, song.artist, song.durationMs).isNotEmpty()
            } catch (_: IOException) {
                // El sitio no contesta: se intenta en la próxima vuelta, sin perder su lugar.
                return Result.success()
            }
            if (found) {
                notify(song)
                store.setWatching(song, watching = false)
            } else {
                store.checked(song)
            }
        }
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun notify(song: WatchedSong) {
        val context = applicationContext
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.flac_watch_channel))
                .build(),
        )
        val id = song.hashCode()
        val open = Intent(Intent.ACTION_VIEW, Uri.parse(song.link())).setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(context.getString(R.string.flac_watch_found, song.title))
            .setContentText(context.getString(R.string.flac_watch_found_text))
            .setContentIntent(
                PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, notification) }
    }

    companion object {
        private const val WORK_NAME = "flac-avisos"
        private const val CHANNEL = "flac_watch"
        private const val EVERY_DAYS = 3L

        /** Cada búsqueda tarda hasta medio minuto y Android da 10 minutos por vuelta. */
        private const val MAX_PER_RUN = 15

        /** Sin canciones pendientes no queda nada programado. */
        fun schedule(context: Context, active: Boolean) {
            val work = WorkManager.getInstance(context)
            if (!active) {
                work.cancelUniqueWork(WORK_NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<FlacWatchWorker>(EVERY_DAYS, TimeUnit.DAYS)
                .setInitialDelay(EVERY_DAYS, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
