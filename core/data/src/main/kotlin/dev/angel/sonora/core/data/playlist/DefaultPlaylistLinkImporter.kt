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

/** Vuelve más tarde por lo que le faltó a una lista ([PlaylistLinkImporter.finish]). */
fun interface UnfinishedPlaylists {
    fun finishLater(id: PlaylistId)
}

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
    private val unfinished: UnfinishedPlaylists,
    @ApplicationScope private val scope: CoroutineScope,
) : PlaylistLinkImporter {

    private val _state = MutableStateFlow<LinkImportState>(LinkImportState.Idle)
    override val state: StateFlow<LinkImportState> = _state.asStateFlow()

    private var job: Job? = null
    private var last: String? = null

    override fun findLink(text: String): String? = URL.findAll(text).map { it.value.trimEnd('.', ',', ')') }
        .firstOrNull { link -> readers.any { it.supports(link) } }

    override fun start(link: String) {
        val reader = readers.firstOrNull { it.supports(link) }
        val previous = job?.takeIf { it.isActive }
        when {
            reader == null -> _state.value = LinkImportState.Failed(LinkImportError.UNSUPPORTED)

            // La misma (dos toques, o compartida dos veces): ya viene en camino.
            previous != null && link == last -> Unit

            !network.canStream.value -> _state.value = LinkImportState.Failed(LinkImportError.OFFLINE)

            else -> {
                // Si todavía se importa otra, espera su turno: al compartir dos seguidas, una se perdía sin decir nada.
                if (previous == null) _state.value = LinkImportState.Reading
                last = link
                job = scope.launch {
                    previous?.join()
                    _state.value = LinkImportState.Reading
                    import(reader, link)
                }
            }
        }
    }

    override fun reset() {
        if (_state.value !is LinkImportState.Reading && _state.value !is LinkImportState.Matching) _state.value = LinkImportState.Idle
    }

    override suspend fun refresh(id: PlaylistId): Int {
        val brought = bringMissing(id)
        if (brought.unanswered) unfinished.finishLater(id)
        if (brought.unanswered && brought.added == 0) throw IOException("YouTube no contestó a las búsquedas")
        return brought.added
    }

    override suspend fun finish(id: PlaylistId): Boolean = !bringMissing(id).unanswered

    private class Brought(val added: Int, val unanswered: Boolean)

    private suspend fun bringMissing(id: PlaylistId): Brought {
        val link = playlists.observePlaylist(id).first()?.sourceUrl ?: return Brought(0, unanswered = false)
        val reader = readers.firstOrNull { it.supports(link) } ?: return Brought(0, unanswered = false)
        val songs = playlists.getEntries(id).map { it.track }
        val linked = reader.read(link, have = songs) { _, _ -> }
        // Lo que está y lo que se quitó a mano: una canción borrada de la lista volvía cada semana.
        val present = (songs.map { it.uri } + playlists.removedSongs(id))
            .mapNotNullTo(HashSet()) { RemoteTrack.parseUri(it) }
        val fresh = linked.found.distinctBy { it.source to it.sourceId }.filter { (it.source to it.sourceId) !in present }
        val tracks = if (fresh.isEmpty()) emptyList() else catalog.save(fresh)
        if (tracks.isNotEmpty()) playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
        return Brought(tracks.size, linked.unanswered)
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
                LinkImportState.Failed(if (linked.unanswered) LinkImportError.BUSY else LinkImportError.EMPTY)
            } else {
                val tracks = catalog.save(linked.found.distinctBy { it.source to it.sourceId })
                val name = linked.name.ifBlank { DEFAULT_NAME }
                val id = playlists.create(name)
                playlists.addTracks(id, tracks.map { it.id }, allowDuplicates = true)
                // Se guarda de dónde vino: así se puede mantener al día.
                if (reader.keepsSource) playlists.setSource(id, link)
                // Con su enlace guardado se sabe cuáles faltan.
                val moreLater = linked.unanswered && reader.keepsSource
                if (moreLater) unfinished.finishLater(id)
                LinkImportState.Done(id, name, matched = tracks.size, total = linked.total, tracks = tracks, moreLater = moreLater)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Lista privada o borrada, servicio caído o una respuesta que cambió de forma.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            val offline = e is IOException && !network.canStream.value
            if (!offline) Faults.note(ErrorCode.PLAYLIST_LINK, e)
            LinkImportState.Failed(if (offline) LinkImportError.OFFLINE else LinkImportError.UNREADABLE)
        }
    }

    private companion object {
        val URL = Regex("""https?://\S+""")
        const val DEFAULT_NAME = "Lista importada"
    }
}
