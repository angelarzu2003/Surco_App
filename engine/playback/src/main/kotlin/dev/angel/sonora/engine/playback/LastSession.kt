package dev.angel.sonora.engine.playback

import android.content.Context
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dónde te quedaste: la cola, la canción, el segundo, aleatorio, repetir y el nombre de la lista. Se guarda en cada
 * cambio, cada [PERIODIC_MS] mientras suena y al cerrarse el servicio; al abrir la app la cola vuelve en pausa, lista
 * para seguir con ▶ (no se carga nada hasta entonces: una canción en línea no gasta datos solo por abrir la app).
 *
 * Se guardan los ids de la cola tal cual ("track:42#r-…"), así se conserva qué puso el recomendador. Las canciones que
 * ya no existen (borradas del teléfono) se saltan.
 */
internal class LastSession(
    context: Context,
    private val library: LibraryRepository,
    /** Con qué id se guarda cada entrada de la cola (ver [LiveQueue.toSave]). */
    private val toSave: (mediaId: String) -> String = { it },
) {

    data class Saved(
        val ids: List<String>,
        val index: Int,
        val positionMs: Long,
        val shuffle: Boolean,
        val repeatMode: Int,
        val title: String?,
    )

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Esta vez ya hubo algo en la cola. Antes de eso, el reproductor vacío no dice nada: al encender el teléfono Android
     * prende el servicio y a veces lo apaga enseguida, o las canciones guardadas no aparecen por un rato (la tarjeta SD
     * sin leer), y guardar esa cola vacía borraba dónde te quedaste.
     */
    private var used = false

    /** Lo que suena ahora; se escribe en segundo plano (apply) para no frenar el hilo principal. */
    fun save(player: Player) {
        if (player.mediaItemCount == 0) {
            if (used) prefs.edit { clear() }
            return
        }
        used = true
        val ids = (0 until player.mediaItemCount).map { toSave(player.getMediaItemAt(it).mediaId) }
        val (kept, index) = window(ids, player.currentMediaItemIndex)
        prefs.edit {
            putString(KEY_IDS, kept.joinToString(SEPARATOR))
            putInt(KEY_INDEX, index)
            putLong(KEY_POSITION, player.currentPosition.coerceAtLeast(0L))
            putBoolean(KEY_SHUFFLE, player.shuffleModeEnabled)
            putInt(KEY_REPEAT, player.repeatMode)
            putString(KEY_TITLE, player.playlistMetadata.title?.toString())
        }
    }

    fun read(): Saved? {
        val ids = prefs.getString(KEY_IDS, null)?.split(SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()
        if (ids.isEmpty()) return null
        return Saved(
            ids = ids,
            index = prefs.getInt(KEY_INDEX, 0).coerceIn(0, ids.lastIndex),
            positionMs = prefs.getLong(KEY_POSITION, 0L),
            shuffle = prefs.getBoolean(KEY_SHUFFLE, false),
            repeatMode = prefs.getInt(KEY_REPEAT, Player.REPEAT_MODE_OFF),
            title = prefs.getString(KEY_TITLE, null),
        )
    }

    /** Ya restaurada, guarda en cada cambio de cola, canción, pausa, salto, aleatorio o repetir, y cada rato mientras suena. */
    fun watch(player: Player, scope: CoroutineScope) {
        if (player.mediaItemCount > 0) used = true
        player.addListener(
            object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(*SAVE_ON)) save(player)
                }
            },
        )
        scope.launch {
            while (isActive) {
                delay(PERIODIC_MS)
                if (player.isPlaying) save(player)
            }
        }
    }

    /** La cola guardada con sus canciones, lista para ponerla; null si no hay nada que retomar. */
    class Loaded(
        val items: List<MediaItem>,
        val index: Int,
        val positionMs: Long,
        val shuffle: Boolean,
        val repeatMode: Int,
        val title: String?,
    )

    suspend fun load(): Loaded? {
        val saved = read() ?: return null
        val trackIds = saved.ids.mapNotNull(MediaIds::trackId)
        val tracks = library.getTracks(trackIds.distinct()).associateBy { it.id }
        val found = saved.ids.map { id -> MediaIds.trackId(id)?.let(tracks::get)?.toMediaItem(id) }
        val (items, index, keepsCurrent) = remap(found, saved.index)
        if (items.isEmpty()) return null
        return Loaded(items, index, if (keepsCurrent) saved.positionMs else 0L, saved.shuffle, saved.repeatMode, saved.title)
    }

    /** Vuelve a poner la cola guardada, en pausa. No hace nada si ya se empezó a escuchar otra cosa. */
    suspend fun restoreInto(player: Player) {
        if (player.mediaItemCount > 0) return
        val loaded = load() ?: return
        // Mientras se leía la base, el usuario pudo poner otra cosa: eso gana.
        if (player.mediaItemCount > 0) return
        player.setMediaItems(loaded.items, loaded.index, loaded.positionMs)
        applyModes(loaded, player)
    }

    /** Aleatorio, repetir y el nombre de la lista. */
    fun applyModes(loaded: Loaded, player: Player) {
        player.shuffleModeEnabled = loaded.shuffle
        player.repeatMode = loaded.repeatMode
        loaded.title?.let { player.playlistMetadata = MediaMetadata.Builder().setTitle(it).build() }
    }

    companion object {
        /** Hay una cola guardada que se puede retomar. */
        fun exists(context: Context): Boolean =
            !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_IDS, null).isNullOrBlank()

        /** [new] toma el lugar de [old] en la cola guardada, en el mismo segundo. */
        fun replace(context: Context, old: TrackId, new: TrackId) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs.getString(KEY_IDS, null)?.split(SEPARATOR) ?: return
            val ids = saved.map { if (MediaIds.trackId(it) == old) MediaIds.withTrack(it, new) else it }
            if (ids != saved) prefs.edit { putString(KEY_IDS, ids.joinToString(SEPARATOR)) }
        }

        internal const val PREFS = "ultima_sesion"
        internal const val KEY_IDS = "ids"
        private const val KEY_INDEX = "index"
        private const val KEY_POSITION = "position"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat"
        private const val KEY_TITLE = "title"
        internal const val SEPARATOR = "\n"
        const val PERIODIC_MS = 15_000L

        /** Una cola enorme (un mix infinito) no se guarda entera: alrededor de la canción actual. */
        const val MAX_ITEMS = 500

        private val SAVE_ON = intArrayOf(
            Player.EVENT_TIMELINE_CHANGED,
            Player.EVENT_MEDIA_ITEM_TRANSITION,
            Player.EVENT_IS_PLAYING_CHANGED,
            Player.EVENT_POSITION_DISCONTINUITY,
            Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
            Player.EVENT_REPEAT_MODE_CHANGED,
            Player.EVENT_PLAYLIST_METADATA_CHANGED,
        )

        /** Como mucho [MAX_ITEMS] alrededor de [index] (más hacia adelante, que es lo que falta escuchar). */
        fun window(ids: List<String>, index: Int, max: Int = MAX_ITEMS): Pair<List<String>, Int> {
            if (ids.size <= max) return ids to index.coerceIn(0, (ids.size - 1).coerceAtLeast(0))
            val before = max / BEFORE_SHARE
            val start = (index - before).coerceIn(0, ids.size - max)
            return ids.subList(start, start + max) to (index - start)
        }

        private const val BEFORE_SHARE = 5

        /**
         * Quita lo que ya no existe y ubica la canción donde te quedaste. Si esa ya no existe, se sigue con la que venía
         * después, desde el principio (el tercer valor dice si se conserva el segundo guardado).
         */
        fun <T : Any> remap(found: List<T?>, index: Int): Triple<List<T>, Int, Boolean> {
            val items = found.filterNotNull()
            if (items.isEmpty()) return Triple(items, 0, false)
            val before = found.take(index).count { it != null }
            val keepsCurrent = found.getOrNull(index) != null
            return Triple(items, before.coerceAtMost(items.lastIndex), keepsCurrent)
        }
    }
}
