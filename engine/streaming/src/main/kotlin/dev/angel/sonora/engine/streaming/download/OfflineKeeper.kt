package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.engine.streaming.di.StreamingScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Lo que el usuario pidió mantener descargado en la pestaña "Sin conexión". */
data class OfflineKeep(val topPlayed: Boolean, val liked: Boolean, val playlists: Set<Long>) {
    val isEmpty: Boolean get() = !topPlayed && !liked && playlists.isEmpty()

    companion object {
        fun of(settings: StreamingSettings) = OfflineKeep(settings.keepTopPlayed, settings.keepLiked, settings.keepPlaylists)
    }
}

/**
 * "Sin conexión": mantiene descargado lo elegido (tus más escuchadas, tus Me gusta, ciertas listas). Cuando algo de eso
 * cambia (un Me gusta nuevo, una canción agregada a la lista) se pone en cola lo que falte; [Downloader] respeta
 * "Descargar solo con Wi-Fi". Lo que ya tiene descarga (en curso, lista o fallida) no se vuelve a pedir: una que falló
 * no entra en un ciclo de reintentos. No borra nada: apagar un interruptor deja lo ya bajado.
 */
@Singleton
class OfflineKeeper @Inject constructor(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val downloads: DownloadStore,
    private val downloader: Downloader,
    @StreamingScope private val scope: CoroutineScope,
) {
    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start() {
        if (job != null) return
        job = scope.launch {
            settings.settings.map { OfflineKeep.of(it.streaming) }
                .distinctUntilChanged()
                .flatMapLatest(::wanted)
                // Agregar 20 canciones a una lista avisa 20 veces: se espera a que se calme.
                .debounce(SETTLE_MS)
                .collect { enqueueMissing(it) }
        }
    }

    /** Las canciones que deberían estar descargadas según [keep]. */
    fun wanted(keep: OfflineKeep): Flow<List<Track>> {
        val sources = buildList {
            if (keep.topPlayed) add(library.observeMostPlayed(TOP_SCAN).map { tracks -> tracks.filter { it.isRemote }.take(TOP_PLAYED) })
            if (keep.liked) add(library.observeTracks(TrackFilter.Liked))
            keep.playlists.forEach { id -> add(playlists.observeEntries(PlaylistId(id)).map { entries -> entries.map { it.track } }) }
        }
        if (sources.isEmpty()) return flowOf(emptyList())
        return combine(sources) { lists -> lists.flatMap { it } }
    }

    private suspend fun enqueueMissing(tracks: List<Track>) {
        val known = downloads.observeAll().first().mapTo(HashSet()) { it.track.id }
        val missing = tracks.filter { it.isRemote && !it.downloaded && it.id !in known }.distinctBy { it.id }
        if (missing.isNotEmpty()) downloader.enqueue(missing)
    }

    companion object {
        /** "Tus más escuchadas": cuántas se mantienen. */
        const val TOP_PLAYED = 50

        /** Se mira más allá de las 50 porque entre las más escuchadas también hay canciones del teléfono. */
        private const val TOP_SCAN = 200
        private const val SETTLE_MS = 3_000L
    }
}
