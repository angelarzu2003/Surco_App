package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.Track
import kotlinx.coroutines.flow.StateFlow

/**
 * Lo que se sabe de una canción del teléfono para reconocerla: el título puede ser el nombre del archivo tal cual
 * ("y2mate.com - caravan_palace_aftermath_imCd-m32oAs"); el artista, vacío si el archivo no trae etiquetas.
 */
data class SongQuery(val title: String, val artist: String, val album: String, val durationMs: Long)

/**
 * La canción reconocida en un catálogo (Deezer, YouTube Music, iTunes): su nombre original y su portada.
 * [renameSuggested]: el nombre del archivo se ve "sucio" ("Artista - Canción (Official Video)", "y2mate…") aunque
 * tenga etiquetas, así que conviene ponerle el original.
 */
data class SongMatch(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUrl: String,
    val renameSuggested: Boolean = false,
    /** El género que dio el catálogo (iTunes lo da; Deezer y YouTube Music no): se guarda como el de su artista. */
    val genre: String? = null,
)

/** Reconoce canciones en catálogos públicos para ponerles su carátula y su nombre original. */
interface ArtworkSearch {
    /**
     * Limpia el nombre, busca en los catálogos y confirma el resultado por título, artista y duración. null si
     * ninguno la tiene (o no hay una coincidencia segura). Lanza [java.io.IOException] si no se pudo preguntar a
     * ningún catálogo (sin red, límite de consultas): no es lo mismo que "no existe".
     */
    suspend fun identify(query: SongQuery): SongMatch?

    /** Descarga la imagen (solo imágenes y de tamaño razonable); [java.io.IOException] si no se pudo. */
    suspend fun download(url: String): ByteArray

    /**
     * La mejor portada de [match]: la suya si está en HD; si no, la de la misma canción en otro catálogo; si ninguno la
     * tiene en HD, la más grande que haya. null si solo hay miniaturas; [java.io.IOException] si no se pudo bajar ninguna.
     */
    suspend fun bestArtwork(match: SongMatch): ByteArray? = download(match.artworkUrl)

    /**
     * Para elegir a mano: lo que los catálogos devuelven al buscar [text], sin exigir que coincida con un archivo (el
     * usuario decide cuál es). Vacío si nada; [java.io.IOException] si no se pudo preguntar.
     */
    suspend fun candidates(text: String, limit: Int): List<SongMatch>
}

/** Progreso de "Buscar carátulas de todas las canciones". */
sealed interface ArtworkFixState {
    data object Idle : ArtworkFixState

    /** Va en la canción [done] + 1 de [total] ([current] es su nombre); total 0 mientras arranca. */
    data class Running(val done: Int, val total: Int, val current: String = "") : ArtworkFixState

    /**
     * [found]: reconocidas en internet, con su carátula y su nombre original; [own]: no se reconocieron, pero el
     * archivo trae su propia imagen; [defaulted]: sin coincidencia ni imagen, quedan con la de Sonora; [pending]: no se
     * pudieron revisar (red, límite de consultas) y se reintentan en la próxima búsqueda.
     */
    data class Done(val found: Int, val defaulted: Int, val pending: Int = 0, val own: Int = 0) : ArtworkFixState

    /** Muchas fallas seguidas (sin red): se detuvo en [done] de [total] y se reanuda sola más tarde. */
    data class Paused(val done: Int, val total: Int) : ArtworkFixState

    data object Offline : ArtworkFixState
}

/** Resultado de buscar la carátula de una sola canción (menú ⋮). */
enum class ArtworkLookup { FOUND, NOT_FOUND, OFFLINE }

/**
 * Recorre las canciones del teléfono una por una: reconoce cada una por su nombre (aunque esté escrito "a la
 * YouTube"), descarga su carátula, la guarda en el teléfono y la liga a la canción (se ve sin red, también en el
 * reproductor), y le pone su nombre original si el archivo no traía etiquetas.
 */
interface ArtworkFixer {
    val state: StateFlow<ArtworkFixState>

    /**
     * Todas las canciones del teléfono, como trabajo de Android en segundo plano (con notificación de progreso): sigue
     * aunque se cierre la app o se apague la pantalla, y si el sistema lo corta se reanuda donde iba.
     */
    fun start()

    /**
     * Lo que hace ese trabajo. [since]: cuándo se pidió la búsqueda; las canciones sin coincidencia revisadas antes se
     * vuelven a buscar, las revisadas después (un trabajo que se reanuda) no. true si terminó; false si se pausó por
     * fallas seguidas (hay que reintentar).
     */
    suspend fun runAll(since: Long, onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> }): Boolean

    /** Una sola canción, aunque ya tenga carátula: la elegida por el usuario la reemplaza si se encuentra. */
    suspend fun findFor(track: Track): ArtworkLookup

    /** La canción que el usuario eligió a mano: descarga su portada, la liga y le pone ese nombre. */
    suspend fun choose(track: Track, match: SongMatch): ArtworkLookup
}
