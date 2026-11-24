package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.RemoteTrack
import kotlinx.coroutines.flow.StateFlow

/** De qué app viene un archivo de "descarga tus datos". */
enum class ExportService { YOUTUBE_MUSIC, SPOTIFY }

/**
 * Una canción leída de la exportación de otra app. De YouTube Music llega su [youtubeId] (y a veces título y artista);
 * de Spotify, título, artista y álbum (hay que buscarla).
 */
data class ExportedSong(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val youtubeId: String? = null,
    val durationMs: Long = 0,
)

data class ExportedPlaylist(val name: String, val songs: List<ExportedSong>)

/**
 * Lo que trae el archivo: listas, los "Me gusta" (en YouTube Music, la lista "Música que me gusta"; en Spotify, las
 * canciones guardadas) y [known]: títulos y artistas por ID de video (de la biblioteca y el historial de YouTube Music),
 * para no tener que preguntarlos.
 */
data class ServiceExport(
    val service: ExportService,
    val playlists: List<ExportedPlaylist>,
    val liked: List<ExportedSong>,
    val known: Map<String, ExportedSong> = emptyMap(),
) {
    val isEmpty: Boolean get() = playlists.all { it.songs.isEmpty() } && liked.isEmpty()
}

/** Encuentra en YouTube Music una canción de otra app y completa los datos de un video del que solo se sabe el ID. */
interface SongFinder {
    /** La misma canción (título, artista y, si se sabe, duración parecidos) o null si no aparece. */
    suspend fun find(title: String, artist: String, durationMs: Long = 0): RemoteTrack?

    /** Título y artista de un video de YouTube del que solo se tiene el ID; null si no se pudo saber. */
    suspend fun describe(youtubeId: String): RemoteTrack?
}

/** Avance de "Importar de YouTube Music o Spotify". */
sealed interface ExportImportState {
    data object Idle : ExportImportState

    data object Reading : ExportImportState

    data class Matching(val service: ExportService, val done: Int, val total: Int) : ExportImportState

    /** [songs] de [total] encontradas; [playlists] listas creadas; [liked] pasadas a "Me gusta". */
    data class Done(val service: ExportService, val playlists: Int, val songs: Int, val total: Int, val liked: Int) : ExportImportState

    data class Failed(val reason: ExportImportError) : ExportImportState
}

enum class ExportImportError {
    /** No es una exportación de Google Takeout (YouTube) ni de Spotify. */
    NOT_AN_EXPORT,

    /** El archivo no se pudo leer o está dañado. */
    UNREADABLE,

    /** Hace falta internet para encontrar las canciones. */
    OFFLINE,

    /** Se leyó, pero no trae canciones (o ninguna se encontró). */
    EMPTY,
}

/**
 * "Importar de YouTube Music o Spotify": lee el .zip de Google Takeout o de "Descargar tus datos" de Spotify, crea las
 * listas en Surco y pasa los "Me gusta". Corre fuera de la pantalla.
 */
interface ServiceExportImporter {
    val state: StateFlow<ExportImportState>

    /** [uri]: el archivo elegido (content://). */
    fun start(uri: String)

    /** Vuelve a [ExportImportState.Idle] al cerrar el aviso (no corta una importación en curso). */
    fun reset()
}
