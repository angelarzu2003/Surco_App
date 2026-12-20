package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.TrackSource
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

/** Una vez que sonó [song] en la otra app, a la hora [atMs] (del historial de YouTube Music). */
data class ExportedPlay(val song: ExportedSong, val atMs: Long)

/** [suggested]: marcada de entrada al elegir qué importar ("Ver más tarde" no: son videos para después). */
data class ExportedPlaylist(val name: String, val songs: List<ExportedSong>, val suggested: Boolean = true)

/**
 * Lo que trae el archivo: listas, los "Me gusta" (en YouTube Music, la lista "Música que me gusta"; en Spotify, las
 * canciones guardadas), [known]: títulos y artistas por ID de video (de la biblioteca y el historial de YouTube Music),
 * para no tener que preguntarlos, y [history]: cada escucha del historial de YouTube Music con su fecha.
 */
data class ServiceExport(
    val service: ExportService,
    val playlists: List<ExportedPlaylist>,
    val liked: List<ExportedSong>,
    val known: Map<String, ExportedSong> = emptyMap(),
    val history: List<ExportedPlay> = emptyList(),
) {
    val isEmpty: Boolean get() = playlists.all { it.songs.isEmpty() } && liked.isEmpty() && history.isEmpty()
}

/** Encuentra en YouTube Music una canción de otra app y completa los datos de un video del que solo se sabe el ID. */
interface SongFinder {
    /** La misma canción (título, artista y, si se sabe, duración parecidos) o null si no aparece. */
    suspend fun find(title: String, artist: String, durationMs: Long = 0): RemoteTrack?

    /** Título y artista de un video de YouTube del que solo se tiene el ID; null si no se pudo saber. */
    suspend fun describe(youtubeId: String): RemoteTrack?
}

/**
 * La canción de un texto compartido desde Surco ([SharedMusic]): con su ID de YouTube basta (sin pedir nada a la red
 * si trae título); sin título se piden sus datos a YouTube, y sin ID se busca por título y artista.
 */
suspend fun SongFinder.resolve(song: SharedMusic.Song): RemoteTrack? {
    val id = song.youtubeId
    return when {
        id != null && song.title.isBlank() -> describe(id)

        id != null -> RemoteTrack(
            TrackSource.YOUTUBE,
            id,
            song.title,
            song.artist,
            durationMs = 0,
            artworkUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        )

        song.title.isNotBlank() -> find(song.title, song.artist)

        else -> null
    }
}

/** Avance de "Importar de YouTube Music o Spotify". */
sealed interface ExportImportState {
    data object Idle : ExportImportState

    data object Reading : ExportImportState

    /**
     * El archivo se leyó: la persona elige qué listas importar ([ServiceExportImporter.confirm]). [playlists] en el
     * orden del archivo; [liked], cuántas canciones irían a "Me gusta"; [history], cuántas escuchas trae el historial.
     */
    data class Choosing(val service: ExportService, val playlists: List<PlaylistChoice>, val liked: Int, val history: Int = 0) :
        ExportImportState

    data class Matching(val service: ExportService, val done: Int, val total: Int) : ExportImportState

    /** [songs] de [total] encontradas; [playlists] listas creadas; [liked] pasadas a "Me gusta"; [plays] escuchas nuevas. */
    data class Done(val service: ExportService, val playlists: Int, val songs: Int, val total: Int, val liked: Int, val plays: Int = 0) :
        ExportImportState

    data class Failed(val reason: ExportImportError) : ExportImportState
}

/** Una lista del archivo para elegir: [index] la identifica al confirmar y al ver su contenido. */
data class PlaylistChoice(val index: Int, val name: String, val songs: Int, val suggested: Boolean)

/** Una canción para ver antes de importar: título y artista si se saben; null si ya no existe en YouTube. */
data class SongPreview(val title: String, val artist: String)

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
 * listas en Surco, pasa los "Me gusta" y, de YouTube Music, el historial de escuchas (para el recomendador y la IA).
 * Corre fuera de la pantalla.
 */
interface ServiceExportImporter {
    val state: StateFlow<ExportImportState>

    /** [uri]: el archivo elegido (content://). Lo lee y pasa a [ExportImportState.Choosing]; todavía no crea nada. */
    fun start(uri: String)

    /** Las canciones de la lista [index] para verlas antes de importar (lo que no se encuentre, como null). */
    suspend fun preview(index: Int): List<SongPreview?>

    /** Importa solo las listas [playlists] (y los "Me gusta" si [liked], y el historial de escuchas si [history]). */
    fun confirm(playlists: Set<Int>, liked: Boolean, history: Boolean = false)

    /** Vuelve a [ExportImportState.Idle] al cerrar el aviso o al cancelar la elección (no corta una importación en curso). */
    fun reset()
}
