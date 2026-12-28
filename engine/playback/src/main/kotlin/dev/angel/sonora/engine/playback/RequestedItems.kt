package dev.angel.sonora.engine.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.engine.playback.auto.AutoBrowseTree

/** Las canciones que alguien pone por la sesión: la propia app, Android Auto o el asistente ("pon Soda Stereo en Surco"). */
@OptIn(UnstableApi::class)
internal class RequestedItems(
    private val tree: AutoBrowseTree,
    private val library: LibraryRepository,
    private val lastSession: LastSession,
) {

    /**
     * La cola que pide Android Auto o el asistente. Tocar una canción dentro de una carpeta pone toda la carpeta desde ahí.
     *
     * Sin nada que poner falla, y Media3 deja todo como estaba: antes recibía una lista vacía y la ponía, así que una
     * búsqueda por voz sin resultados (o "pon música en Surco", sin decir cuál) borraba la cola.
     */
    suspend fun fromOutside(player: Player, items: List<MediaItem>, startIndex: Int, startPositionMs: Long): MediaItemsWithStartPosition {
        val only = items.singleOrNull()
        if (only != null && only.asksForAnything()) return anything(player)
        val folder = only?.let { tree.expand(it) }
        val found = folder?.first ?: withoutAddresses(items)
        if (found.isEmpty()) throw UnsupportedOperationException("Nada que poner")
        // El nombre de la lista que sonaba antes en el teléfono ya no es el de esta cola.
        player.playlistMetadata = MediaMetadata.Builder().setTitle(only?.let { tree.playlistOf(it) }).build()
        return MediaItemsWithStartPosition(found, folder?.second ?: startIndex, startPositionMs)
    }

    /** "Pon música en Surco": lo que ya estaba en la cola, lo de la última vez o, si no hay nada, lo que te gusta. */
    private suspend fun anything(player: Player): MediaItemsWithStartPosition {
        val queue = (0 until player.mediaItemCount).map(player::getMediaItemAt)
        if (queue.isNotEmpty()) {
            // Ya terminó: desde el principio, como ▶.
            val ended = player.playbackState == Player.STATE_ENDED
            val index = if (ended) 0 else player.currentMediaItemIndex
            return MediaItemsWithStartPosition(queue, index, if (ended) 0 else player.currentPosition)
        }
        lastSession.load()?.let {
            lastSession.applyModes(it, player)
            return MediaItemsWithStartPosition(it.items, it.index, it.positionMs)
        }
        val favorites = tree.anything()
        if (favorites.isEmpty()) throw UnsupportedOperationException("Nada que poner")
        return MediaItemsWithStartPosition(favorites, 0, 0)
    }

    /**
     * Una dirección de audio solo la puede dar la propia app: los demás piden canciones por su id o con una búsqueda, y los
     * botones del sistema y los widgets no cambian la cola.
     */
    suspend fun withoutAddresses(items: List<MediaItem>): List<MediaItem> = resolve(
        items.map { item ->
            val metadata = item.requestMetadata.buildUpon().setMediaUri(null).build()
            MediaItem.Builder().setMediaId(item.mediaId).setMediaMetadata(item.mediaMetadata).setRequestMetadata(metadata).build()
        },
    )

    /**
     * Completa los MediaItem que llegan sin URI: desde requestMetadata, buscando la canción por id o, si traen una búsqueda,
     * con los resultados de esa búsqueda.
     */
    suspend fun resolve(items: List<MediaItem>): List<MediaItem> {
        val missing = items
            .filter { it.localConfiguration == null && it.requestMetadata.mediaUri == null }
            .mapNotNull { MediaIds.trackId(it.mediaId) }
        val tracks = if (missing.isEmpty()) emptyMap() else library.getTracks(missing).associateBy { it.id }

        return items.flatMap { item ->
            val query = item.requestMetadata.searchQuery
            when {
                item.localConfiguration != null -> listOf(item)
                item.requestMetadata.mediaUri != null -> listOf(item.buildUpon().setUri(item.requestMetadata.mediaUri).build())
                !query.isNullOrBlank() -> tree.search(query).map { it.toMediaItem() }
                else -> listOfNotNull(MediaIds.trackId(item.mediaId)?.let(tracks::get)?.toMediaItem())
            }
        }
    }

    /** Así llega una petición por voz que no dice qué poner. */
    private fun MediaItem.asksForAnything(): Boolean =
        mediaId.isEmpty() && requestMetadata.mediaUri == null && requestMetadata.searchQuery.isNullOrBlank()
}
