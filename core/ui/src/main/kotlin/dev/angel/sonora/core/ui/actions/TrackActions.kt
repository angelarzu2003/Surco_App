package dev.angel.sonora.core.ui.actions

import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track

/** Acción extra en el menú ⋮ de una canción (por ejemplo "Quitar de la lista"). */
data class MenuAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

/**
 * Acciones sobre canciones disponibles en cualquier pantalla. Las implementa la app, así las
 * funcionalidades no dependen entre sí (la de listas no conoce a la de búsqueda y viceversa). Va una función por
 * acción; partirla obligaría a cada pantalla a pedir varias interfaces.
 */
@Suppress("TooManyFunctions")
@Stable
interface TrackActions {
    /** [from]: nombre de lo que se reproduce (álbum, lista, mix) para "Reproduciendo de…". */
    fun play(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false, from: String? = null)

    /** Lista armada por el recomendador: lo que se salte le enseña al bandido. */
    fun playRecommended(tracks: List<Track>, startIndex: Int = 0, from: String? = null)

    /** Radio a partir de una canción (parecidas, con transiciones suaves). */
    fun startRadio(track: Track)

    /**
     * Como Selecciones rápidas de YouTube Music: [track] suena ya y su radio (parecidas) se va sumando detrás, sin esperar
     * a que el recomendador responda.
     */
    fun playAsRadio(track: Track, from: String? = null) = startRadio(track)
    fun playNext(tracks: List<Track>)
    fun addToQueue(tracks: List<Track>)
    fun saveToPlaylist(tracks: List<Track>)
    fun toggleLike(track: Track)
    fun openMenu(track: Track, extraActions: List<MenuAction> = emptyList())

    /** Resultados en línea: se guardan en la base (para cola, historial y listas) y se reproducen. */
    fun playRemote(tracks: List<RemoteTrack>, startIndex: Int = 0, from: String? = null)

    /** Un resultado en línea como [playAsRadio]: suena ya y su mix llega detrás. */
    fun playRemoteAsRadio(track: RemoteTrack) = playRemote(listOf(track))
    fun openRemoteMenu(track: RemoteTrack)
    fun download(tracks: List<Track>)
    fun removeDownload(track: Track)

    /** Descarga una versión concreta elegida en "Opciones de calidad". */
    fun downloadOption(track: RemoteTrack, format: StreamCandidate)

    /** Borra del teléfono los archivos de estas canciones (solo las locales), con confirmación. */
    fun deleteFromDevice(tracks: List<Track>)

    /**
     * Mix infinito: descarga las próximas 50 canciones (el mix se alarga lo necesario). Sin [tracks], las de la cola
     * que está sonando ("A continuación").
     */
    fun downloadMix(tracks: List<Track>? = null)

    /** La página del artista: sus álbumes y todas sus canciones (al tocar su nombre en una canción). */
    fun openArtist(name: String) = Unit

    /** Radio de un artista: artistas parecidos y, como mucho, 1 de cada 3 canciones suyas (mejora 5.2 de la IA). */
    fun startArtistRadio(name: String) = Unit

    /** Apaga "Solo descargadas": se vuelve a buscar y escuchar en línea. */
    fun listenOnline() = Unit
}

/** Para vistas previas y pruebas de UI. */
object NoOpTrackActions : TrackActions {
    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, from: String?) = Unit
    override fun playRecommended(tracks: List<Track>, startIndex: Int, from: String?) = Unit
    override fun startRadio(track: Track) = Unit
    override fun playNext(tracks: List<Track>) = Unit
    override fun addToQueue(tracks: List<Track>) = Unit
    override fun saveToPlaylist(tracks: List<Track>) = Unit
    override fun toggleLike(track: Track) = Unit
    override fun openMenu(track: Track, extraActions: List<MenuAction>) = Unit
    override fun playRemote(tracks: List<RemoteTrack>, startIndex: Int, from: String?) = Unit
    override fun openRemoteMenu(track: RemoteTrack) = Unit
    override fun download(tracks: List<Track>) = Unit
    override fun removeDownload(track: Track) = Unit
    override fun downloadOption(track: RemoteTrack, format: StreamCandidate) = Unit
    override fun deleteFromDevice(tracks: List<Track>) = Unit
    override fun downloadMix(tracks: List<Track>?) = Unit
}

val LocalTrackActions = staticCompositionLocalOf<TrackActions> { NoOpTrackActions }
