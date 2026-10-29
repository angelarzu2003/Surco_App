package dev.angel.sonora.core.data.playlist

import dev.angel.sonora.core.data.di.ApplicationScope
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
