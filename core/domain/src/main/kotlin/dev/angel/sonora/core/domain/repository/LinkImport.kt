package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.Track
import kotlinx.coroutines.flow.StateFlow

/** Una lista de otra app leída desde su enlace: [found] son sus canciones ya encontradas en un catálogo de Sonora. */
data class LinkedPlaylist(val name: String, val found: List<RemoteTrack>, val total: Int)

/** Lee listas de otra app (YouTube Music, Spotify) desde su enlace y encuentra cada canción para poder escucharla. */
interface PlaylistLinkReader {
    /** ¿Es un enlace de lista que este lector entiende? */
    fun supports(link: String): Boolean

    /**
     * ¿Se guarda el enlace en la lista importada, para traer después lo que le agreguen allá? No en las listas
     * compartidas desde otro Surco: son una copia, sin un original que se actualice.
     */
    val keepsSource: Boolean get() = true

    /**
     * Lee la lista y encuentra sus canciones; [onProgress] avisa tras cada una. Lanza [java.io.IOException] si la
     * lista no se pudo leer (privada, borrada, sin red).
     */
    suspend fun read(link: String, onProgress: suspend (done: Int, total: Int) -> Unit): LinkedPlaylist
}

/** Avance de "Importar desde un enlace". */
sealed interface LinkImportState {
    data object Idle : LinkImportState

    data object Reading : LinkImportState

    data class Matching(val done: Int, val total: Int) : LinkImportState

    /** [tracks]: las canciones de la lista nueva (para descargarlas todas). */
    data class Done(val playlistId: PlaylistId, val name: String, val matched: Int, val total: Int, val tracks: List<Track>) :
        LinkImportState

    data class Failed(val reason: LinkImportError) : LinkImportState
}

enum class LinkImportError {
    /** No es un enlace de lista de YouTube, YouTube Music o Spotify. */
    UNSUPPORTED,

    /** Sin conexión. */
    OFFLINE,

    /** La lista es privada, se borró o el servicio no respondió. */
    UNREADABLE,

    /** Se leyó, pero ninguna canción se encontró. */
    EMPTY,
}

/**
 * "Importar desde un enlace": crea una lista de Sonora con las canciones de una lista de YouTube Music o Spotify. Corre
 * fuera de la pantalla (se puede salir mientras busca).
 */
interface PlaylistLinkImporter {
    val state: StateFlow<LinkImportState>

    /** El enlace de lista dentro de un texto compartido ("Escucha esto: https://…"), o null si no hay uno. */
    fun findLink(text: String): String?

    fun start(link: String)

    /** Vuelve a [LinkImportState.Idle] (al cerrar la hoja). */
    fun reset()

    /**
     * Mantiene al día una lista importada: vuelve a leer su enlace y agrega al final las canciones nuevas (no quita
     * nada: el usuario pudo haberla editado). Devuelve cuántas agregó; [java.io.IOException] si no se pudo leer.
     */
    suspend fun refresh(id: PlaylistId): Int

    /** [refresh] de todas las listas importadas (el trabajo semanal); devuelve cuántas canciones agregó en total. */
    suspend fun refreshAll(): Int
}
