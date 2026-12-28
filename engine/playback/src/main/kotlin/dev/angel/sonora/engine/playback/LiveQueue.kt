package dev.angel.sonora.engine.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.PlayQueue
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * La cola de [PlaybackService] o, con el servicio apagado, la que quedó guardada ([LastSession]). No lo enciende: las
 * descargas también terminan con la app cerrada, y para cambiar una canción de lugar no hace falta un reproductor.
 * Todo en el hilo principal, como el reproductor.
 */
@Singleton
class LiveQueue @Inject constructor(@ApplicationContext private val context: Context) : PlayQueue {

    private sealed interface Service {
        data object Off : Service

        /** Ya leyó la cola guardada y todavía no la pone: puede traer la canción de antes. */
        data object Starting : Service

        class On(val player: Player) : Service
    }

    private val service = MutableStateFlow<Service>(Service.Off)

    /** Las que siguen puestas y la versión que tomará su lugar. */
    private val waiting = mutableMapOf<TrackId, TrackId>()

    internal fun starting() {
        service.value = Service.Starting
    }

    internal fun started(player: Player) {
        service.value = Service.On(player)
    }

    internal fun stopped() {
        service.value = Service.Off
    }

    /** Con qué id se guarda [mediaId]: si su canción espera cambio, al volver a abrir la app ya es la nueva. */
    internal fun toSave(mediaId: String): String =
        MediaIds.trackId(mediaId)?.let(waiting::get)?.let { MediaIds.withTrack(mediaId, it) } ?: mediaId

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun replace(old: TrackId, new: Track) = withContext(Dispatchers.Main) {
        waiting[old] = new.id
        try {
            LastSession.replace(context, old, new.id)
            var wasOn = false
            service.flatMapLatest { it.released(old, new) }.first { released ->
                wasOn = wasOn || !released
                released
            }
            // Con fundido, su final todavía suena mientras entra la siguiente; y falta anotar que se escuchó.
            if (wasOn) delay(FADE_OUT)
        } finally {
            waiting -= old
        }
    }

    override suspend fun arrange(keys: List<String>) = withContext(Dispatchers.Main) {
        val player = (service.value as? Service.On)?.player ?: return@withContext
        val first = player.currentMediaItemIndex + 1
        val upcoming = (first until player.mediaItemCount).map(player::getMediaItemAt)
        val place = keys.withIndex().associate { (index, key) -> key to index }
        val arranged = upcoming.sortedBy { place[it.mediaId] ?: Int.MAX_VALUE }
        if (arranged != upcoming) player.replaceMediaItems(first, player.mediaItemCount, arranged)
    }

    /** true cuando [old] ya no se usa; se vuelve a mirar cada vez que cambia algo en el reproductor. */
    private fun Service.released(old: TrackId, new: Track): Flow<Boolean> = when (this) {
        Service.Off -> flowOf(true)
        Service.Starting -> emptyFlow()
        is Service.On -> player.changes().map { player.swap(old, new) }
    }

    private companion object {
        val FADE_OUT = 30.seconds
    }
}

/** Avisa al empezar y cuando cambia la canción, la cola, el segundo o si suena o no. */
private fun Player.changes(): Flow<Unit> = callbackFlow {
    val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(*WATCHED)) trySend(Unit)
        }
    }
    addListener(listener)
    trySend(Unit)
    awaitClose { removeListener(listener) }
}.conflate()

private val WATCHED = intArrayOf(
    Player.EVENT_TIMELINE_CHANGED,
    Player.EVENT_MEDIA_ITEM_TRANSITION,
    Player.EVENT_POSITION_DISCONTINUITY,
    Player.EVENT_IS_PLAYING_CHANGED,
)

/** Cambia todas menos las que se están usando. true si ya no queda ninguna de [old]. */
private fun Player.swap(old: TrackId, new: Track): Boolean {
    val inUse = setOf(currentMediaItemIndex, if (isAlmostDone(isPlaying, duration, currentPosition)) nextMediaItemIndex else C.INDEX_UNSET)
    val (busy, free) = (0 until mediaItemCount)
        .filter { MediaIds.trackId(getMediaItemAt(it).mediaId) == old }
        .partition { it in inUse }
    free.forEach { replaceMediaItem(it, new.toMediaItem(MediaIds.withTrack(getMediaItemAt(it).mediaId, new.id))) }
    return busy.isEmpty()
}

/**
 * A la que suena le queda poco: el reproductor ya está leyendo la siguiente (con el chip de audio, hasta 50 s antes) y
 * quitársela dejaría un silencio entre las dos.
 */
internal fun isAlmostDone(isPlaying: Boolean, durationMs: Long, positionMs: Long): Boolean =
    isPlaying && durationMs != C.TIME_UNSET && durationMs - positionMs < ALMOST_DONE_MS

private val ALMOST_DONE_MS = 1.minutes.inWholeMilliseconds
