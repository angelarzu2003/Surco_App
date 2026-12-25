package dev.angel.sonora.engine.streaming.download

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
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

/** Lo que el usuario borra no se vuelve a bajar solo: antes regresaba a los pocos segundos y "Borrar" parecía no servir. */
internal fun StreamingSettings.notKeeping(tracks: Set<Long>): StreamingSettings =
    if (OfflineKeep.of(this).isEmpty) this else copy(keepExcept = keepExcept + tracks)

/** Lo pidió él mismo: vuelve a mantenerse como las demás. */
internal fun StreamingSettings.keepingAgain(tracks: Set<Long>): StreamingSettings = copy(keepExcept = keepExcept - tracks)

/**
 * "Sin conexión": mantiene descargado lo elegido (tus más escuchadas, tus Me gusta, ciertas listas). Cuando algo de eso
 * cambia (un Me gusta nuevo, una canción agregada a la lista) se pone en cola lo que falte; [Downloader] respeta
 * "Descargar solo con Wi-Fi". Lo que ya tiene descarga (en curso, lista o fallida) no se vuelve a pedir: una que falló
 * no entra en un ciclo de reintentos (el repaso diario, [refresh], la vuelve a intentar). Tampoco lo que el usuario borró
 * ([StreamingSettings.keepExcept]). No borra nada: apagar un interruptor deja lo ya bajado.
 */
@Singleton
class OfflineKeeper @Inject constructor(
    private val settings: SettingsRepository,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val downloads: DownloadStore,
    private val downloader: Downloader,
    private val refreshWork: OfflineRefresh,
    @StreamingScope private val scope: CoroutineScope,
) {
    private var job: Job? = null

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start() {
        if (job != null) return
        job = scope.launch {
            quietly { downloader.repair() }
            launch {
                settings.settings.map { it.streaming.downloadOnWifiOnly to it.streaming.keepWhileCharging }
                    .distinctUntilChanged()
                    .drop(1)
                    .keepTrying(ErrorCode.DOWNLOAD_UPKEEP)
                    .collect { quietly { downloader.applyRules() } }
            }
            launch {
                // El repaso diario sigue a los interruptores (Wi-Fi, cargador, nada que mantener).
                settings.settings.map { OfflineRefreshPlan.of(it.streaming) }
                    .distinctUntilChanged()
                    .keepTrying(ErrorCode.DOWNLOAD_UPKEEP)
                    .collect { quietly { refreshWork.schedule(it) } }
            }
            settings.settings.map { OfflineKeep.of(it.streaming) }
                .distinctUntilChanged()
                .flatMapLatest(::wanted)
                // Agregar 20 canciones a una lista avisa 20 veces: se espera a que se calme.
                .debounce(SETTLE_MS)
                .keepTrying(ErrorCode.DOWNLOAD_UPKEEP)
                .collect { tracks -> quietly { enqueueMissing(tracks, retryFailed = false) } }
        }
    }

    /**
     * El repaso diario ([OfflineRefreshWorker]): pone en cola lo que falte, también lo que falló antes (un día después
     * puede que ya se pueda). Devuelve cuántas canciones puso en cola.
     */
    suspend fun refresh(): Int {
        val keep = OfflineKeep.of(settings.settings.first().streaming)
        if (keep.isEmpty) return 0
        return enqueueMissing(wanted(keep).first(), retryFailed = true)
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

    /** Un error en un repaso no detiene los siguientes (antes, uno solo dejaba "Sin conexión" parado hasta cerrar la app). */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.DOWNLOAD_UPKEEP, e)
        }
    }

    private suspend fun enqueueMissing(tracks: List<Track>, retryFailed: Boolean): Int {
        val except = settings.settings.first().streaming.keepExcept
        val missing = missingFrom(tracks.filter { it.id.value !in except }, downloads.observeAll().first(), retryFailed)
        if (missing.isNotEmpty()) downloader.enqueueAutomatic(missing)
        return missing.size
    }

    companion object {
        /**
         * Las de [tracks] que hay que pedir: en línea, sin archivo y sin descarga anotada. Lo que falló solo se repite con
         * [retryFailed] (en el repaso diario): al momento entraría en un ciclo de reintentos.
         */
        fun missingFrom(tracks: List<Track>, known: List<Download>, retryFailed: Boolean): List<Track> {
            val skip = known.filter { !retryFailed || it.state != DownloadState.FAILED }.mapTo(HashSet()) { it.track.id }
            return tracks.filter { it.isRemote && !it.downloaded && it.id !in skip }.distinctBy { it.id }
        }

        /** "Tus más escuchadas": cuántas se mantienen. */
        const val TOP_PLAYED = 50

        /** Se mira más allá de las 50 porque entre las más escuchadas también hay canciones del teléfono. */
        private const val TOP_SCAN = 200
        private const val SETTLE_MS = 3_000L
    }
}
