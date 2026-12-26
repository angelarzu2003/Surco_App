package dev.angel.sonora.engine.playback

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dev.angel.sonora.core.domain.model.ArtworkUrls
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.QueueItem
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import java.util.UUID

/**
 * Ids de MediaItem:
 * - "track:42" para navegar (Android Auto).
 * - "track:42#<uuid>" en la cola, para que la misma canción pueda estar dos veces con claves distintas.
 * - "track:42#r-<uuid>" si la puso el recomendador: el origen viaja en el id porque los extras no siempre cruzan
 *   del controlador a la sesión.
 */
internal object MediaIds {
    const val ROOT = "root"
    const val SONGS = "songs"
    const val PLAYLISTS = "playlists"
    private const val PLAYLIST_PREFIX = "playlist:"
    private const val TRACK_PREFIX = "track:"
    private const val INSTANCE_SEPARATOR = '#'

    fun track(id: TrackId): String = "$TRACK_PREFIX${id.value}"

    private const val RECOMMENDED_MARK = "r-"

    fun queueInstance(id: TrackId, origin: PlayOrigin = PlayOrigin.MANUAL): String {
        val mark = if (origin == PlayOrigin.RECOMMENDATION) RECOMMENDED_MARK else ""
        return "${track(id)}$INSTANCE_SEPARATOR$mark${UUID.randomUUID()}"
    }

    /** Lo que distingue a esta entrada de la cola, aunque su canción cambie de versión. */
    fun instance(mediaId: String): String = mediaId.substringAfter(INSTANCE_SEPARATOR, mediaId)

    /** La misma entrada de la cola (su lugar y quién la puso) con la canción [id]. */
    fun withTrack(mediaId: String, id: TrackId): String = "${track(id)}$INSTANCE_SEPARATOR${instance(mediaId)}"

    fun origin(mediaId: String): PlayOrigin =
        if (mediaId.substringAfter(INSTANCE_SEPARATOR, "").startsWith(RECOMMENDED_MARK)) PlayOrigin.RECOMMENDATION else PlayOrigin.MANUAL

    fun trackId(mediaId: String): TrackId? = mediaId.takeIf { it.startsWith(TRACK_PREFIX) }
        ?.removePrefix(TRACK_PREFIX)
        ?.substringBefore(INSTANCE_SEPARATOR)
        ?.toLongOrNull()
        ?.let(::TrackId)

    fun playlist(id: Long): String = "$PLAYLIST_PREFIX$id"

    fun playlistId(mediaId: String): Long? =
        mediaId.takeIf { it.startsWith(PLAYLIST_PREFIX) }?.removePrefix(PLAYLIST_PREFIX)?.toLongOrNull()
}

/**
 * El URI va también en requestMetadata: al cruzar del controlador a la sesión Media3 descarta
 * localConfiguration, y la sesión lo recupera de ahí (ver PlaybackService.onAddMediaItems).
 */
internal fun Track.toMediaItem(mediaId: String = MediaIds.queueInstance(id)): MediaItem {
    val mediaUri = uri.toUri()
    return MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(mediaUri)
        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(mediaUri).build())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist.ifEmpty { null })
                .setAlbumTitle(album.ifEmpty { null })
                // Notificación, pantalla de bloqueo y widget: la portada en HD (no pueden probar varias).
                .setArtworkUri(ArtworkUrls.best(artworkUri)?.toUri())
                .setDurationMs(durationMs)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()
}

internal fun browsableItem(mediaId: String, title: String, mediaType: Int): MediaItem = MediaItem.Builder()
    .setMediaId(mediaId)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .build(),
    )
    .build()

internal fun MediaItem.toQueueItem(): QueueItem? {
    val trackId = MediaIds.trackId(mediaId) ?: return null
    return QueueItem(
        key = mediaId,
        trackId = trackId,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        artworkUri = mediaMetadata.artworkUri?.toString(),
        durationMs = mediaMetadata.durationMs ?: 0,
        recommended = MediaIds.origin(mediaId) == PlayOrigin.RECOMMENDATION,
        artistLinkable = (requestMetadata.mediaUri ?: localConfiguration?.uri)?.scheme !in PHONE_SCHEMES,
    )
}

/** Archivos del teléfono (MediaStore o ruta): lo en línea, también lo descargado desde la app, usa su propio esquema. */
private val PHONE_SCHEMES = setOf("content", "file")
