package dev.angel.sonora.core.domain.repository

import androidx.paging.PagingData
import dev.angel.sonora.core.domain.model.AddToPlaylistResult
import dev.angel.sonora.core.domain.model.AlbumSummary
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ArtistSummary
import dev.angel.sonora.core.domain.model.AudioEffectsSettings
import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.GenreSummary
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.Playlist
import dev.angel.sonora.core.domain.model.PlaylistEntry
import dev.angel.sonora.core.domain.model.PlaylistFormat
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.domain.model.PlaylistSnapshot
import dev.angel.sonora.core.domain.model.ProviderEvent
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.Recap
import dev.angel.sonora.core.domain.model.RecapPeriod
import dev.angel.sonora.core.domain.model.RecommendationSettings
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.SearchResults
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.model.TrackSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface LibraryRepository {
    fun observeTracks(filter: TrackFilter, sort: TrackSort = TrackSort.TITLE): Flow<List<Track>>

    /** Igual que [observeTracks], por páginas (para las listas que pueden tener miles de canciones). */
    fun pageTracks(filter: TrackFilter, sort: TrackSort = TrackSort.TITLE): Flow<PagingData<Track>>
    fun observeTrack(id: TrackId): Flow<Track?>
    fun observeAlbums(): Flow<List<AlbumSummary>>
    fun observeArtists(): Flow<List<ArtistSummary>>
    fun observeGenres(): Flow<List<GenreSummary>>
    fun observeFolders(): Flow<List<FolderSummary>>
    fun observeAlbum(albumId: Long): Flow<AlbumSummary?>
    fun observeRecentlyAdded(limit: Int): Flow<List<Track>>
    fun observeRecentlyPlayed(limit: Int): Flow<List<Track>>
    fun observeMostPlayed(limit: Int): Flow<List<Track>>
    fun observeTrackCount(): Flow<Int>
    suspend fun getTracks(ids: List<TrackId>): List<Track>

    /** Cuáles de estas canciones ya se escucharon alguna vez. */
    suspend fun playedAmong(ids: List<TrackId>): Set<TrackId> = emptySet()
    suspend fun search(query: String): SearchResults

    /**
     * Para cuando [search] no encontró nada: busca lo de tu biblioteca que se parece a lo escrito (ver SpellFix), y dice qué fue
     * en [SearchResults.similarTo]. [strict]: solo lo que casi seguro es eso.
     */
    suspend fun searchSimilar(query: String, strict: Boolean): SearchResults = SearchResults.empty(query)
    suspend fun setLiked(id: TrackId, liked: Boolean)

    /** "Me gusta" a varias de una vez, en el orden en que deben verse: la primera queda arriba de todas. */
    suspend fun likeAll(ids: List<TrackId>)

    /** Mueve una canción dentro de "Me gusta" (orden propio del usuario; las recién marcadas van arriba). */
    suspend fun moveLiked(id: TrackId, toIndex: Int)
    fun observeFeedback(id: TrackId): Flow<Feedback?>

    /** null borra la señal. */
    suspend fun setFeedback(id: TrackId, feedback: Feedback?)
}

interface LibraryScanner {
    val state: StateFlow<ScanState>

    /** Todas las carpetas con música que vio el último escaneo, incluidas las excluidas. */
    val availableFolders: StateFlow<List<FolderSummary>>

    /** Las carpetas que el usuario le abrió a Sonora, con lo que hay en cada una. */
    val musicFolders: StateFlow<List<MusicFolder>>

    /** Si además se dio el permiso de Android para ver toda la música del teléfono. */
    val phoneAccess: StateFlow<Boolean>

    /** Avance mientras se leen las etiquetas de archivos nuevos; null si no se está leyendo. */
    val scanProgress: StateFlow<ScanProgress?>

    /** Lee la música. [again]: se pidió a mano, así que también se vuelve a buscar portada para lo que no tenía. */
    suspend fun scan(again: Boolean = false)

    /** Vuelve a escanear sola cuando cambian los archivos de música del teléfono. */
    fun startWatching()

    /** Guarda el permiso de la carpeta recién elegida en el selector del sistema y la escanea. */
    suspend fun addFolder(uri: String)

    /** La quita de la biblioteca y suelta el permiso; los archivos no se tocan. */
    suspend fun removeFolder(uri: String)

    /** Elegir de nuevo una carpeta sin acceso: conserva historial y listas de lo que siga ahí. */
    suspend fun replaceFolder(old: String, new: String)
}

interface PlaylistRepository {
    fun observePlaylists(): Flow<List<Playlist>>
    fun observePlaylist(id: PlaylistId): Flow<Playlist?>
    fun observeEntries(id: PlaylistId): Flow<List<PlaylistEntry>>
    suspend fun getEntries(id: PlaylistId): List<PlaylistEntry>
    suspend fun create(name: String, description: String = ""): PlaylistId
    suspend fun update(id: PlaylistId, name: String, description: String)

    /** Guarda de qué lista de otra app viene (para "Actualizar desde el enlace"). */
    suspend fun setSource(id: PlaylistId, sourceUrl: String?)
    suspend fun setCover(id: PlaylistId, coverUri: String?)

    /** Borra y devuelve lo necesario para "Deshacer". */
    suspend fun delete(id: PlaylistId): PlaylistSnapshot?
    suspend fun restore(snapshot: PlaylistSnapshot)

    /** Si [allowDuplicates] es false y alguna ya está, no agrega nada y avisa. */
    suspend fun addTracks(id: PlaylistId, trackIds: List<TrackId>, allowDuplicates: Boolean): AddToPlaylistResult
    suspend fun moveEntry(id: PlaylistId, entryId: Long, toIndex: Int)
    suspend fun removeEntry(id: PlaylistId, entryId: Long): PlaylistEntry?
    suspend fun restoreEntry(id: PlaylistId, entry: PlaylistEntry)

    /**
     * Las canciones (su URI) que se quitaron a mano de una lista importada por enlace: al ponerla al día no vuelven a
     * entrar. Si se agregan otra vez, dejan de estar aquí.
     */
    suspend fun removedSongs(id: PlaylistId): Set<String>

    /** Al recuperar una copia: lo que ya se había quitado de esa lista ([removedSongs]). */
    suspend fun rememberRemoved(id: PlaylistId, uris: Set<String>)
}

/** Listas hacia archivos M3U o CSV que el usuario elige con el selector del sistema (leerlos: [ServiceExportImporter]). */
interface PlaylistTransfer {
    /** Devuelve cuántas canciones se escribieron. */
    suspend fun export(id: PlaylistId, format: PlaylistFormat, destination: String): Int
}

/** Búsquedas recientes (plan: "Búsqueda en línea… historial, sugerencias"); se guardan cifradas en el teléfono. */
interface SearchHistoryRepository {
    /** Más reciente primero, sin repetidas. */
    val recentSearches: Flow<List<String>>

    /** No guarda nada con el historial en pausa ("Tus datos"). */
    suspend fun addSearch(query: String)

    suspend fun removeSearch(query: String)

    suspend fun clearSearches()
}

interface PlaybackHistoryRepository {
    suspend fun record(event: PlayEvent)

    /**
     * Guarda escuchas de otra app. Las que ya estaban (misma canción y mismo momento) no se repiten, así que se puede
     * importar el mismo archivo otra vez. Con el historial en pausa no guarda nada. Devuelve cuántas se agregaron.
     */
    suspend fun importPlays(plays: List<ImportedPlay>): Int
}

/** Resumen mensual y anual sobre el historial de escuchas. */
interface RecapRepository {
    /** Meses y años con escuchas, del más reciente al más antiguo (cada año después de sus meses). */
    suspend fun periods(): List<RecapPeriod>

    suspend fun recap(period: RecapPeriod): Recap
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)

    /** Paleta del tema Rosa; [customColor] solo con la paleta "custom". */
    suspend fun setPastelPalette(id: String, customColor: Int? = null)
    suspend fun setCrossfadeSeconds(seconds: Int)
    suspend fun setAutomix(enabled: Boolean)
    suspend fun setSkipSilence(enabled: Boolean)
    suspend fun setVisualizer(enabled: Boolean)
    suspend fun setPerformanceMode(mode: PerformanceMode)
    suspend fun setReorderLocked(locked: Boolean)
    suspend fun setHiddenVideos(enabled: Boolean)
    suspend fun setSkipSponsors(enabled: Boolean)
    suspend fun setVideoBackgroundAudio(enabled: Boolean)
    suspend fun setAutoBackupFolder(folder: String?)
    suspend fun setRestoreOffered()
    suspend fun setPhoneAccessAsked()
    suspend fun setDataFolderAsked()
    suspend fun setDownloadsInSonoraFolder(enabled: Boolean)
    suspend fun setHistoryInDataFolder(enabled: Boolean)
    suspend fun setFolderExcluded(path: String, excluded: Boolean)

    /** Igual que [setFolderExcluded] para muchas carpetas a la vez (una sola escritura). */
    suspend fun setFoldersExcluded(paths: Set<String>, excluded: Boolean)

    /** Ver [AppSettings.refreshRateHz]. */
    suspend fun setRefreshRate(hz: Int)
    suspend fun setMusicFolders(uris: Set<String>)
    suspend fun updateStreaming(transform: (StreamingSettings) -> StreamingSettings)
    suspend fun updateAudio(transform: (AudioEffectsSettings) -> AudioEffectsSettings)
    suspend fun updateRecommendations(transform: (RecommendationSettings) -> RecommendationSettings)
}

/** Pistas en línea guardadas en la base (ver ADR 0007). */
interface RemoteTrackRepository {
    /** Inserta las nuevas, actualiza los datos de las que ya estaban y las devuelve en el mismo orden. */
    suspend fun upsert(tracks: List<RemoteTrack>): List<Track>
    suspend fun get(source: TrackSource, sourceId: String): Track?

    /** Pone [url] como portada de la canción solo si no tiene ninguna. */
    suspend fun setMissingArtwork(id: TrackId, url: String)

    /**
     * Borra las que solo se abrieron (sin escuchas, listas, "Me gusta" ni descarga) antes de [epochSec], menos las de
     * [keep] (la cola guardada: borrarlas rompía la cola y, al terminar de sonar, la escucha no tenía canción).
     */
    suspend fun pruneOrphans(epochSec: Long, keep: Set<Long> = emptySet()): Int
}

/** Registro de descargas. Quien descarga de verdad es [dev.angel.sonora.core.domain.streaming.Downloader]. */
interface DownloadStore {
    fun observeAll(): Flow<List<Download>>
    fun observe(id: TrackId): Flow<Download?>
    suspend fun get(id: TrackId): Download?
    suspend fun file(id: TrackId): DownloadedFile?
    suspend fun markQueued(ids: List<TrackId>)
    suspend fun markRunning(id: TrackId, provider: ProviderId, totalBytes: Long?)
    suspend fun updateProgress(id: TrackId, downloadedBytes: Long)
    suspend fun markDone(id: TrackId, file: DownloadedFile)
    suspend fun markFailed(id: TrackId, error: String?)
    suspend fun delete(id: TrackId)
}

/** Letras guardadas en el teléfono (se ven sin red). */
interface LyricsCache {
    suspend fun get(id: TrackId): CachedLyrics?
    suspend fun put(id: TrackId, lyrics: CachedLyrics)
}

/** Cuánto se adelanta (+) o se atrasa (−) la letra de cada canción, en ms: 0 si no se ajustó. */
interface LyricsOffsets {
    fun observe(id: TrackId): Flow<Long>
    suspend fun set(id: TrackId, offsetMs: Long)
}

/** Letra guardada dentro del archivo (etiquetas LYRICS / USLT), en LRC o texto plano. */
interface EmbeddedLyricsSource {
    suspend fun read(track: Track): String?
}

/** Letra de una canción: primero la guardada, si no la pide en línea (LRCLIB) y la guarda. */
interface LyricsRepository {
    suspend fun get(track: Track): Lyrics?

    /** Como [get], pero pregunta a las fuentes en línea aunque hace poco no hubieran tenido letra ("Buscar de nuevo"). */
    suspend fun refresh(track: Track): Lyrics? = get(track)
}

/** Eventos de cada proveedor de las últimas horas, para el puntaje de la cadena y el Diagnóstico. */
interface ProviderHealthStore {
    suspend fun record(event: ProviderEvent)
    suspend fun since(epochMs: Long): List<ProviderEvent>
    fun observeSince(epochMs: Long): Flow<List<ProviderEvent>>
    suspend fun deleteBefore(epochMs: Long)
}

/** Guarda las portadas elegidas por el usuario como copias propias de la app (nunca la imagen original). */
interface PlaylistCoverStore {
    /** Importa la imagen de [sourceUri] y devuelve el URI de la copia, o null si no se pudo leer. */
    suspend fun import(playlistId: PlaylistId, sourceUri: String): String?
    suspend fun delete(playlistId: PlaylistId)
}
