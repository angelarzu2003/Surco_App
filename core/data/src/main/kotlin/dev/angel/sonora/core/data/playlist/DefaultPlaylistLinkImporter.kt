package dev.angel.sonora.core.data.playlist

import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.repository.LinkImportError
import dev.angel.sonora.core.domain.repository.LinkImportState
import dev.angel.sonora.core.domain.repository.PlaylistLinkImporter
import dev.angel.sonora.core.domain.repository.PlaylistLinkReader
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * "Importar desde un enlace". Lee la lista con el lector que la entiende ([PlaylistLinkReader], uno por servicio),
 * guarda sus canciones como pistas en línea y crea con ellas una lista de Sonora con el mismo nombre. Corre en el
 * alcance de la app: sigue aunque se cierre la hoja o se cambie de pantalla.
 */
@Singleton
class DefaultPlaylistLinkImporter @Inject constructor(
    private val readers: Set<@JvmSuppressWildcards PlaylistLinkReader>,
    private val catalog: OnlineCatalog,
    private val playlists: PlaylistRepository,
    private val network: NetworkStatus,
    @ApplicationScope private val scope: CoroutineScope,
) : PlaylistLinkImporter {

    private val _state = MutableStateFlow<LinkImportState>(LinkImportState.Idle)
    override val state: StateFlow<LinkImportState> = _state.asStateFlow()

    private var job: Job? = null

    override fun findLink(text: String): String? = URL.findAll(text).map { it.value.trimEnd('.', ',', ')') }
        .firstOrNull { link -> readers.any { it.supports(link) } }

    override fun start(link: String) {
        val reader = readers.firstOrNull { it.supports(link) }
        when {
            reader == null -> _state.value = LinkImportState.Failed(LinkImportError.UNSUPPORTED)

            !network.canStream.value -> _state.value = LinkImportState.Failed(LinkImportError.OFFLINE)

            else -> {
                job?.cancel()
                _state.value = LinkImportState.Reading
                job = scope.launch { import(reader, link) }
            }
        }
    }

    override fun reset() {
        if (_state.value !is LinkImportState.Reading && _state.value !is LinkImportState.Matching) _state.value = LinkImportState.Idle
    }

    override suspend fun refresh(id: PlaylistId): Int {
        val link = playlists.observePlaylist(id).first()?.sourceUrl ?: return 0
        val reader = readers.firstOrNull { it.supports(link) } ?: return 0
        val linked = reader.read(link) { _, _ -> }
        val present = playlists.getEntries(id).mapNotNullTo(HashSet()) { RemoteTrack.parseUri(it.track.uri) }
        val fresh = linked.found.distinctBy { it.source to it.sourceId }.filter { (it.source to it.sourceId) !in present }
        if (fresh.isEmpty()) return 0
        val tracks = catalog.save(fresh)
        playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
        return tracks.size
    }

    override suspend fun refreshAll(): Int = playlists.observePlaylists().first()
        .filter { it.sourceUrl != null }
        .sumOf { playlist ->
            try {
                refresh(playlist.id)
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Una lista que ya no se puede leer (privada, borrada) no impide actualizar las demás.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.PLAYLIST_REFRESH, e)
                0
            }
        }

    private suspend fun import(reader: PlaylistLinkReader, link: String) {
        _state.value = try {
            val linked = reader.read(link) { done, total -> _state.value = LinkImportState.Matching(done, total) }
            if (linked.found.isEmpty()) {
                LinkImportState.Failed(LinkImportError.EMPTY)
            } else {
                val tracks = catalog.save(linked.found.distinctBy { it.source to it.sourceId })
                val name = linked.name.ifBlank { DEFAULT_NAME }
                val id = playlists.create(name)
                playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
                // Se guarda de dónde vino: así se puede mantener al día.
                if (reader.keepsSource) playlists.setSource(id, link)
                LinkImportState.Done(id, name, matched = tracks.size, total = linked.total, tracks = tracks)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Lista privada o borrada, servicio caído o una respuesta que cambió de forma.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            val offline = e is IOException && !network.canStream.value
            LinkImportState.Failed(if (offline) LinkImportError.OFFLINE else LinkImportError.UNREADABLE)
        }
    }

    private companion object {
        val URL = Regex("""https?://\S+""")
        const val DEFAULT_NAME = "Lista importada"
    }
}
