package dev.angel.sonora.engine.playback.auto

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.HomeRecommendations
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.recommendation.Recommender
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.engine.playback.MediaIds
import dev.angel.sonora.engine.playback.R
import dev.angel.sonora.engine.playback.browsableItem
import dev.angel.sonora.engine.playback.toMediaItem
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lo que Android Auto (y otros navegadores de medios) ven de Sonora (plan: "modo coche… Android Auto completo"): tus
 * recomendaciones y mixes, lo reciente, Me gusta, descargas, listas y canciones, con búsqueda y "pon … en Sonora" por voz.
 *
 * Las canciones llevan la carpeta en su id (`track:42#in-recent`): al tocar una, suena toda la carpeta desde ahí.
 */
class AutoBrowseTree @Inject constructor(
    @ApplicationContext private val context: Context,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val recommender: Recommender,
    private val downloads: DownloadStore,
    private val catalog: OnlineCatalog,
) {

    fun root(): MediaItem = browsableItem(MediaIds.ROOT, context.getString(R.string.browse_root), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        MediaIds.ROOT -> listOfNotNull(
            folder(FOR_YOU, R.string.browse_for_you, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            folder(MIXES, R.string.browse_mixes, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder(RECENT, R.string.browse_recent, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            folder(LIKED, R.string.browse_liked, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            folder(DOWNLOADS, R.string.browse_downloads, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
            folder(MediaIds.PLAYLISTS, R.string.browse_playlists, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder(MediaIds.SONGS, R.string.browse_songs, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
        )

        MIXES -> home().clusterMixes.mapIndexed { index, mix ->
            // "Mix 1 · Faros, Ruta" como en Inicio: número y los artistas que lo definen.
            val title = context.getString(R.string.browse_mix_number, index + 1)
            browsableItem(
                "$MIX_PREFIX$index",
                if (mix.label.isBlank()) title else "$title · ${mix.label}",
                MediaMetadata.MEDIA_TYPE_PLAYLIST,
            )
        }

        MediaIds.PLAYLISTS -> playlists.observePlaylists().first()
            .map { browsableItem(MediaIds.playlist(it.id.value), it.name, MediaMetadata.MEDIA_TYPE_PLAYLIST) }

        else -> tracksIn(parentId).map { it.toMediaItem("${MediaIds.track(it.id)}$IN$parentId") }
    }

    /** Las canciones de una carpeta, en el orden en que se muestran. */
    private suspend fun tracksIn(parentId: String): List<Track> = when {
        parentId == FOR_YOU -> home().let { it.forYou?.tracks ?: it.discoveries?.tracks }.orEmpty()

        parentId == RECENT -> library.observeRecentlyPlayed(LIST_LIMIT).first()

        parentId == LIKED -> library.observeTracks(TrackFilter.Liked).first()

        parentId == DOWNLOADS -> downloads.observeAll().first().filter { it.state == DownloadState.DONE }.map { it.track }

        parentId == MediaIds.SONGS -> library.observeTracks(TrackFilter.All).first()

        parentId.startsWith(MIX_PREFIX) -> parentId.removePrefix(MIX_PREFIX).toIntOrNull()
            ?.let { home().clusterMixes.getOrNull(it) }?.tracks.orEmpty()

        else -> MediaIds.playlistId(parentId)?.let { playlists.getEntries(PlaylistId(it)) }?.map { it.track }.orEmpty()
    }

    /**
     * Si [item] se tocó dentro de una carpeta, toda la carpeta desde esa canción; null si es una canción suelta.
     * Lo recomendado se marca como recomendación (cuenta para el recomendador igual que en el teléfono).
     */
    suspend fun expand(item: MediaItem): Pair<List<MediaItem>, Int>? {
        val parent = item.mediaId.substringAfter(IN, "").takeIf { it.isNotEmpty() } ?: return null
        val tracks = tracksIn(parent)
        val start = tracks.indexOfFirst { it.id == MediaIds.trackId(item.mediaId) }.takeIf { it >= 0 } ?: return null
        val origin = if (parent == FOR_YOU || parent.startsWith(MIX_PREFIX)) PlayOrigin.RECOMMENDATION else PlayOrigin.MANUAL
        return tracks.map { it.toMediaItem(MediaIds.queueInstance(it.id, origin)) } to start
    }

    /** La lista de donde se tocó [item], para el nombre de la cola; null si no fue en una lista tuya. */
    suspend fun playlistOf(item: MediaItem): String? = MediaIds.playlistId(item.mediaId.substringAfter(IN, ""))
        ?.let { playlists.observePlaylist(PlaylistId(it)).first()?.name }

    /** "Pon música en Surco", sin decir cuál: "Para ti" o, si todavía no hay recomendaciones, tus canciones mezcladas. */
    suspend fun anything(): List<MediaItem> {
        val recommended = tracksIn(FOR_YOU)
        if (recommended.isEmpty()) return tracksIn(MediaIds.SONGS).shuffled().map { it.toMediaItem() }
        return recommended.map { it.toMediaItem(MediaIds.queueInstance(it.id, PlayOrigin.RECOMMENDATION)) }
    }

    /** Búsqueda (pantalla del auto o por voz): primero tu biblioteca; si no hay nada, los catálogos en línea. */
    suspend fun search(query: String): List<Track> {
        val text = query.trim()
        if (text.isEmpty()) return emptyList()
        val local = library.search(text).tracks
        if (local.isNotEmpty()) return local.take(SEARCH_LIMIT)
        val online = try {
            catalog.search(text).bySource.values.firstOrNull { it.isNotEmpty() }.orEmpty().take(SEARCH_LIMIT)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin red o catálogo caído: el auto muestra "sin resultados", no un error.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SEARCH_RESULTS, e)
            emptyList()
        }
        return if (online.isEmpty()) emptyList() else catalog.save(online)
    }

    /** Con la app recién abierta el recomendador puede tardar: el auto no se queda esperando. */
    private suspend fun home(): HomeRecommendations =
        withTimeoutOrNull(HOME_TIMEOUT_MS) { recommender.observeHome().first() } ?: HomeRecommendations()

    private fun folder(id: String, label: Int, type: Int) = browsableItem(id, context.getString(label), type)

    private companion object {
        const val FOR_YOU = "for-you"
        const val MIXES = "mixes"
        const val MIX_PREFIX = "mix:"
        const val RECENT = "recent"
        const val LIKED = "liked"
        const val DOWNLOADS = "downloads"
        const val IN = "#in-"
        const val LIST_LIMIT = 50
        const val SEARCH_LIMIT = 20
        const val HOME_TIMEOUT_MS = 5_000L
    }
}
