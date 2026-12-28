package dev.angel.sonora.core.data.library

import android.content.Context
import android.media.MediaMetadataRetriever
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.ArtworkTarget
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.ArtistGenreStore
import dev.angel.sonora.core.domain.repository.ArtworkFixState
import dev.angel.sonora.core.domain.repository.ArtworkFixer
import dev.angel.sonora.core.domain.repository.ArtworkLookup
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** La imagen que trae el archivo adentro, o null. Si no trae, Android usa cualquier .jpg de su carpeta (p. ej. una foto tuya). */
fun interface EmbeddedArtworkProbe {
    fun embeddedArtwork(uri: String): ByteArray?
}

class RetrieverArtworkProbe @Inject constructor(@ApplicationContext private val context: Context) : EmbeddedArtworkProbe {
    override fun embeddedArtwork(uri: String): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri.toUri())
            retriever.embeddedPicture
        } catch (
            // Archivo dañado, borrado o sin permiso: se trata como "sin carátula".
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: RuntimeException,
        ) {
            null
        } finally {
            retriever.release()
        }
    }
}

/** Arranca "Buscar carátulas de todas" como trabajo de Android (ver [ArtworkWorker]); [since] es cuándo se pidió. */
fun interface ArtworkScheduler {
    fun schedule(since: Long)
}

/**
 * "Buscar carátulas". Recorre todas las canciones del teléfono (las mismas que cuenta "Volver a escanear"), una por
 * una y en el orden de la biblioteca:
 * 1. Reconoce la canción por su nombre aunque esté escrito "a la YouTube" ([ArtworkSearch.identify] limpia el nombre,
 *    busca en Deezer, YouTube Music e iTunes y confirma por título, artista y duración).
 * 2. Descarga su portada, la guarda en el teléfono ([ArtworkStore]) y la liga a la canción con un `file://`: se ve en
 *    la biblioteca y en el reproductor, también sin red.
 * 3. Si el archivo no traía etiquetas, o su nombre se ve "sucio" aunque las tenga ("Artista - Canción (Official
 *    Video)"), le pone su nombre original ("Caravan Palace · Aftermath").
 * 4. Si el nombre no sirve, se reconoce por cómo suena ([SoundRecognition]: huella acústica y AcoustID).
 * 5. Si tampoco, se queda con la imagen que trae el archivo (guardada aparte: Android la compartiría con toda la
 *    carpeta), con la de su álbum o su carpeta si es una portada de verdad ([PhoneCoverCheck]), o sin ninguna. Desde el
 *    menú ⋮ se puede elegir a mano ([choose]).
 * Se saltan las ya reconocidas y las bien etiquetadas que traen su propia carátula. Las canciones de un mismo álbum
 * comparten la consulta y la imagen. Una canción que falla (red, límite de consultas) queda para la próxima; con
 * [MAX_FAILURES_IN_A_ROW] seguidas se pausa todo. Si el sistema corta el trabajo, al reanudarse sigue donde iba.
 */
@Singleton
class DefaultArtworkFixer @Inject constructor(
    private val trackDao: TrackDao,
    private val search: ArtworkSearch,
    private val store: ArtworkStore,
    private val probe: EmbeddedArtworkProbe,
    private val network: NetworkStatus,
    private val config: StreamingConfig,
    private val scheduler: ArtworkScheduler,
    private val sound: SoundRecognition,
    @IoDispatcher private val io: CoroutineDispatcher,
    private val genres: ArtistGenreStore,
) : ArtworkFixer {

    private val _state = MutableStateFlow<ArtworkFixState>(ArtworkFixState.Idle)
    override val state: StateFlow<ArtworkFixState> = _state.asStateFlow()

    private val running = Mutex()

    override fun start() {
        if (!network.canStream.value) {
            _state.value = ArtworkFixState.Offline
            return
        }
        if (_state.value !is ArtworkFixState.Running) _state.value = ArtworkFixState.Running(0, 0)
        scheduler.schedule(System.currentTimeMillis())
    }

    override suspend fun findFor(track: Track): ArtworkLookup = withContext(io) {
        if (track.isRemote) return@withContext ArtworkLookup.NOT_FOUND
        if (!network.canStream.value) return@withContext ArtworkLookup.OFFLINE
        // En las canciones del teléfono el id de MediaStore es el final del URI (content://media/…/audio/media/123).
        val sourceId = track.uri.substringAfterLast('/')
        val match = try {
            recognize(SongQuery(track.title, track.artist, track.album, track.durationMs), sourceId)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
            return@withContext ArtworkLookup.OFFLINE
        } ?: return@withContext ArtworkLookup.NOT_FOUND
        val renamed = trackDao.artworkOverrides().any { it.sourceId == sourceId && it.title != null }
        val rename = track.artist.isBlank() || match.first.renameSuggested || renamed
        linkFound(sourceId, match.second, match.first.takeIf { rename })
        learnGenre(track, null, match.first)
        ArtworkLookup.FOUND
    }

    override suspend fun choose(track: Track, match: SongMatch): ArtworkLookup = withContext(io) {
        if (track.isRemote) return@withContext ArtworkLookup.NOT_FOUND
        val artwork = try {
            download(match.artworkUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
            return@withContext ArtworkLookup.OFFLINE
        }
        // Elegida por el usuario: es esa canción, así que también lleva su nombre.
        linkFound(track.uri.substringAfterLast('/'), artwork, match)
        ArtworkLookup.FOUND
    }

    override suspend fun runAll(since: Long, onProgress: suspend (done: Int, total: Int) -> Unit): Boolean = withContext(io) {
        // Un solo recorrido a la vez (el trabajo de Android y una prueba nunca se pisan).
        running.withLock { run(since, onProgress) }
    }

    internal suspend fun run(since: Long = Long.MAX_VALUE, onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> }): Boolean {
        if (!network.canStream.value) {
            _state.value = ArtworkFixState.Offline
            return false
        }
        val overrides = trackDao.artworkOverrides().associateBy { it.sourceId }
        val targets = trackDao.artworkTargets()
        // Las descargadas de internet ya traen la portada de su catálogo; se cuentan para que el total sea el mismo de
        // "Volver a escanear".
        val downloaded = trackDao.downloadedOnlineCount()
        val total = targets.size + downloaded
        val byAlbum = HashMap<String, String>()
        val tally = Tally()
        for ((index, track) in targets.withIndex()) {
            _state.value = ArtworkFixState.Running(index, total, track.displayName())
            val known = alreadyDecided(track, overrides[track.sourceId], since)
            if (known != null) tally.add(known) else tally.addChecked(tryCheck(track, byAlbum))
            if (tally.failuresInARow >= MAX_FAILURES_IN_A_ROW) {
                _state.value = ArtworkFixState.Paused(index + 1, total)
                return false
            }
            onProgress(index + 1, total)
        }
        if (downloaded > 0) onProgress(total, total)
        store.prune(trackDao.artworkOverrides().mapNotNullTo(HashSet()) { it.artworkUri })
        _state.value = tally.done(downloaded)
        return true
    }

    /** Lo que ya se sabe de una canción sin preguntar en internet; null si hay que buscarla. */
    private suspend fun alreadyDecided(track: ArtworkTarget, previous: ArtworkOverrideEntity?, since: Long): Outcome? = when {
        previous != null && isSettled(previous, since) -> when {
            previous.found -> Outcome.FOUND
            else -> withoutMatch(track, previous.artworkUri)
        }

        // Bien etiquetada y con su propia carátula: no hay nada que corregir.
        previous == null && hasRealAlbum(track) && probe.embeddedArtwork(track.uri) != null -> Outcome.OWN

        else -> null
    }

    /** Null si falló: red, límite de consultas o una respuesta que no se entiende. Esa canción queda para la próxima. */
    private suspend fun tryCheck(track: ArtworkTarget, byAlbum: MutableMap<String, String>): Outcome? = try {
        check(track, byAlbum)
    } catch (e: CancellationException) {
        throw e
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.LIBRARY_ARTWORK, e)
        null
    }

    /** Cuentas de un recorrido. */
    private class Tally {
        private val outcomes = IntArray(Outcome.entries.size)
        private var failed = 0

        /** Solo cuentan las que se preguntaron: una ya resuelta no quiere decir que la red volvió. */
        var failuresInARow = 0
            private set

        fun add(outcome: Outcome) {
            outcomes[outcome.ordinal]++
        }

        /** Resultado de buscarla; null si falló. */
        fun addChecked(outcome: Outcome?) {
            if (outcome == null) {
                failed++
                failuresInARow++
            } else {
                add(outcome)
                failuresInARow = 0
            }
        }

        fun done(downloaded: Int) = ArtworkFixState.Done(
            found = outcomes[Outcome.FOUND.ordinal] + downloaded,
            defaulted = outcomes[Outcome.DEFAULT.ordinal],
            pending = failed,
            own = outcomes[Outcome.OWN.ordinal],
        )
    }

    private enum class Outcome { FOUND, OWN, DEFAULT }

    /** Busca una canción y guarda lo que se decidió. Lanza excepción si no se pudo preguntar o descargar. */
    private suspend fun check(track: ArtworkTarget, byAlbum: MutableMap<String, String>): Outcome {
        val albumKey = sharedAlbumKey(track)
        albumKey?.let(byAlbum::get)?.let { artwork ->
            linkFound(track.sourceId, artwork, null)
            return Outcome.FOUND
        }
        delay(config.artworkLookupInterval)
        val album = track.album.takeIf { hasRealAlbum(track) }.orEmpty()
        recognize(SongQuery(track.title, track.artist, album, track.durationMs), track.sourceId)?.let { (match, cover) ->
            if (albumKey != null) byAlbum[albumKey] = cover
            // Con etiquetas de verdad y un nombre limpio se respeta el que puso el usuario; si no, el del catálogo.
            linkFound(track.sourceId, cover, match.takeIf { track.artist.isBlank() || it.renameSuggested })
            learnGenre(null, track, match)
            return Outcome.FOUND
        }
        val embedded = probe.embeddedArtwork(track.uri)
        val artwork = embedded?.let { store.save("$EMBEDDED_KEY${track.sourceId}", it) }
        link(ArtworkOverrideEntity(track.sourceId, artwork, System.currentTimeMillis(), found = false, version = VERSION))
        return withoutMatch(track, artwork)
    }

    /**
     * Qué canción es y su portada ya guardada: por el nombre y, si así no sale, por cómo suena. Reconocida pero solo con
     * miniaturas es como no encontrada: queda su imagen o la de Sonora.
     */
    private suspend fun recognize(query: SongQuery, sourceId: String): Pair<SongMatch, String>? =
        withCover(search.identify(query)) ?: withCover(sound.identify(sourceId, query.durationMs))

    private suspend fun withCover(match: SongMatch?): Pair<SongMatch, String>? =
        match?.let { found -> bestArtwork(found)?.let { found to it } }

    /** Sin reconocer: [own] es la imagen que trae el archivo; si no, cuenta la de su álbum o su carpeta, ya revisada. */
    private fun withoutMatch(track: ArtworkTarget, own: String?): Outcome =
        if (own != null || PhoneCover.ownerOf(track.artworkUri) != null) Outcome.OWN else Outcome.DEFAULT

    /**
     * Ya no hace falta revisarla: reconocida con esta versión de la búsqueda, o revisada sin suerte después de que se
     * pidió esta búsqueda (un trabajo que se reanuda). Las no reconocidas en búsquedas anteriores se vuelven a buscar.
     */
    private fun isSettled(previous: ArtworkOverrideEntity, since: Long): Boolean =
        previous.version >= VERSION && (previous.found || previous.checkedAt >= since)

    /**
     * ¿Tiene un álbum de verdad? Sin artista, o cuando el "álbum" es el nombre de la carpeta (Android lo pone así a los
     * archivos sin etiquetas, y todo lo de "Download" o "WhatsApp Audio" terminaría con la misma carátula), no.
     */
    private fun hasRealAlbum(track: ArtworkTarget): Boolean {
        val folderName = track.folder?.trimEnd('/')?.substringAfterLast('/')
        return track.artist.isNotBlank() && track.album.isNotBlank() && !track.album.equals(folderName, ignoreCase = true)
    }

    /** Clave para que las canciones de un mismo álbum compartan carátula, o null si no hay un álbum de verdad. */
    private fun sharedAlbumKey(track: ArtworkTarget): String? =
        if (hasRealAlbum(track)) "${track.artist.lowercase()}/${track.album.lowercase()}" else null

    private fun ArtworkTarget.displayName(): String = if (artist.isBlank()) title else "$artist · $title"

    private suspend fun download(url: String): String = store.save(url, search.download(url))

    /** La mejor portada que haya (HD si algún catálogo la tiene), ya guardada; null si solo hay miniaturas. */
    private suspend fun bestArtwork(match: SongMatch): String? = search.bestArtwork(match)?.let { store.save(match.artworkUrl, it) }

    /**
     * El género que dio el catálogo al reconocerla (iTunes) queda como el de su artista, para la música sin etiqueta:
     * con el nombre del archivo y con el del catálogo (pueden escribirse distinto).
     */
    private suspend fun learnGenre(track: Track?, target: ArtworkTarget?, match: SongMatch) {
        val genre = match.genre?.takeIf { it.isNotBlank() } ?: return
        listOfNotNull(track?.artist, target?.artist, match.artist)
            .filter { it.isNotBlank() }
            .distinct()
            .forEach { genres.remember(it, genre) }
    }

    /** Liga la carátula encontrada y, con [rename], el nombre original. */
    private suspend fun linkFound(sourceId: String, artwork: String, rename: SongMatch?) {
        val override = ArtworkOverrideEntity(
            sourceId = sourceId,
            artworkUri = artwork,
            checkedAt = System.currentTimeMillis(),
            found = true,
            title = rename?.title?.shortName(),
            artist = rename?.artist?.shortName(),
            album = rename?.album?.takeIf { it.isNotBlank() }?.shortName(),
            version = VERSION,
        )
        link(override)
    }

    private suspend fun link(found: ArtworkOverrideEntity) {
        // Un nombre escrito a mano se respeta: la búsqueda solo cambia la portada.
        val edited = trackDao.artworkOverride(found.sourceId)?.takeIf { it.userEdited }
        val override = edited?.let { found.copy(title = it.title, artist = it.artist, album = it.album, userEdited = true) } ?: found
        trackDao.upsertArtworkOverride(override)
        // Sin ninguna nueva se queda la portada de su carpeta: antes, buscar las de todas la quitaba.
        val cover = override.artworkUri
        if (cover != null) trackDao.setLocalArtwork(override.sourceId, cover) else trackDao.dropSavedArtwork(override.sourceId)
        val title = override.title
        val artist = override.artist
        if (title != null && artist != null) trackDao.renameLocal(override.sourceId, title, artist, override.album)
    }

    private companion object {
        /** Tantas fallas seguidas son falta de red o un bloqueo del catálogo: mejor pausar y reintentar luego. */
        const val MAX_FAILURES_IN_A_ROW = 10

        /**
         * Versión de la búsqueda; lo revisado por una anterior se revisa de nuevo. 2: reconoce nombres de archivo
         * "sucios" y corrige el nombre (la 1 solo buscaba "Artista - Título" exactos). 3: reconoce por el sonido las
         * que no se encuentran por nombre y renombra también las etiquetadas con nombre "sucio".
         */
        const val VERSION = 3

        const val EMBEDDED_KEY = "embedded:"
    }
}
