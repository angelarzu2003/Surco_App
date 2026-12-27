package dev.angel.sonora.core.data.library

import androidx.room.withTransaction
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.TrackQueries.UNCHECKED_COVERS
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.PhoneCoverRow
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * La dirección de la portada de una canción que da Android. La de su álbum ([unchecked]) no es de fiar: Android toma la imagen
 * del primer archivo y, si no trae, cualquier .jpg de la carpeta, también una foto personal; y a lo que no tiene etiquetas le
 * pone de álbum la carpeta entera. La de una canción ([of]) solo se guarda cuando [PhoneCoverCheck] ya vio que es una portada.
 */
internal object PhoneCover {
    private const val SONG = "content://media/external/audio/media/"
    private const val COVER = "/albumart"

    fun unchecked(albumId: Long): String = UNCHECKED_COVERS + albumId

    fun of(sourceId: String): String = SONG + sourceId + COVER

    fun isUnchecked(uri: String?): Boolean = uri?.startsWith(UNCHECKED_COVERS) == true

    /** De qué canción sale una portada ya revisada; null si no es de estas. */
    fun ownerOf(uri: String?): String? = uri?.takeIf { it.startsWith(SONG) && it.endsWith(COVER) }?.removeSurrounding(SONG, COVER)
}

/**
 * Deja solo portadas de verdad en la música que da Android. A cada canción le toca:
 * 1. La imagen que trae su archivo. Si varias de un álbum traen la misma, comparten la dirección.
 * 2. Sin imagen, la de su álbum (solo con etiquetas de verdad) o la de su carpeta. La de la carpeta vale si es casi cuadrada (las
 *    fotos no lo son) y además se llama como portada ("cover.jpg") o ahí no hay más que ese álbum.
 * 3. Ninguna: se ve la nota, y "Buscar carátulas" le puede poner la suya.
 *
 * Abrir un archivo cuesta unos milisegundos: se hace una sola vez, después de leer la música y sin hacerla esperar, y
 * [LocalTrackSync] conserva el resultado mientras el archivo no cambie.
 */
@Singleton
class PhoneCoverCheck @Inject constructor(
    private val db: SonoraDatabase,
    private val trackDao: TrackDao,
    private val pictures: SongPictures,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val running = Mutex()

    /** [again]: también las que se quedaron sin portada, porque en su carpeta puede haber una nueva. */
    suspend fun run(again: Boolean = false) = withContext(io) {
        running.withLock { if (again || trackDao.hasUncheckedCovers()) check(again) }
    }

    private suspend fun check(again: Boolean) {
        val songs = trackDao.phoneCovers()
        val pending = songs.filter { PhoneCover.isUnchecked(it.artworkUri) || (again && it.artworkUri == null && !it.decided) }
        val covers = coversInUse(songs, pending)
        val bare = ArrayList<PhoneCoverRow>()
        // Por tandas, para no perder lo hecho si se cierra la app a la mitad.
        pending.chunked(AT_ONCE).forEach { some ->
            val found = ArrayList<Pair<String, String?>>()
            inParallel(some) { it to pictures.own(it.uri) }.forEach { (song, picture) ->
                when (picture) {
                    is OwnPicture.Found -> {
                        val cover = covers.getOrPut(song.albumId to picture.mark) { PhoneCover.of(song.sourceId) }
                        found += song.sourceId to cover
                    }

                    OwnPicture.None -> bare += song

                    // No se pudo abrir ahora: se queda sin revisar para la próxima.
                    OwnPicture.Unknown -> Unit
                }
            }
            save(found)
        }
        save(borrowed(bare, songs, covers))
    }

    /** Las imágenes que ya dan portada a los álbumes de [pending]: si una canción nueva trae la misma, la comparte. */
    private suspend fun coversInUse(songs: List<PhoneCoverRow>, pending: List<PhoneCoverRow>): MutableMap<Pair<Long?, Int>, String> {
        val albums = pending.mapTo(HashSet()) { it.albumId }
        val owners = songs.mapNotNullTo(HashSet()) { PhoneCover.ownerOf(it.artworkUri) }
        val inUse = LinkedHashMap<Pair<Long?, Int>, String>()
        val lenders = songs.filter { it.sourceId in owners && it.albumId in albums }
        inParallel(lenders) { it to pictures.own(it.uri) }.forEach { (song, picture) ->
            if (picture is OwnPicture.Found) inUse[song.albumId to picture.mark] = PhoneCover.of(song.sourceId)
        }
        return inUse
    }

    /** Las que no traen imagen: la de su álbum o la de su carpeta, si es una portada. */
    private suspend fun borrowed(
        bare: List<PhoneCoverRow>,
        songs: List<PhoneCoverRow>,
        covers: Map<Pair<Long?, Int>, String>,
    ): List<Pair<String, String?>> {
        val byAlbum = songs.groupBy { it.albumId }
        val albumsIn = songs.groupBy({ it.place }, { it.albumId }).mapValues { it.value.toSet().size }
        val ofAlbum = HashMap<Long?, String>().apply { covers.forEach { (key, cover) -> putIfAbsent(key.first, cover) } }
        val named = ConcurrentHashMap<String, Boolean>()
        val groups = bare.groupBy { it.albumId to it.place }.values.toList()
        return inParallel(groups) { group ->
            val song = group.first()
            val real = isRealAlbum(byAlbum.getValue(song.albumId))
            val cover = ofAlbum[song.albumId].takeIf { real } ?: nullOnFault(ErrorCode.LIBRARY_ARTWORK) {
                val alone = real && albumsIn[song.place] == 1
                val isCover = alone || named.getOrPut(song.place) { pictures.hasNamedCover(song.uri) }
                PhoneCover.of(song.sourceId).takeIf { isCover && pictures.isSquare(song.uri) }
            }
            group.map { it.sourceId to cover }
        }.flatten()
    }

    /** Sin etiquetas, Android pone de álbum el nombre de la carpeta: ahí cada canción va por su cuenta. */
    private fun isRealAlbum(songs: List<PhoneCoverRow>): Boolean {
        val tagged = songs.filterNot { it.renamed }
        if (tagged.isEmpty() || tagged.any { it.artist.isBlank() }) return false
        val folderName = tagged.any { it.album.equals(it.folder?.trimEnd('/')?.substringAfterLast('/'), ignoreCase = true) }
        return !folderName || tagged.distinctBy { it.artist.lowercase() }.size == 1
    }

    private suspend fun save(covers: List<Pair<String, String?>>) {
        if (covers.isEmpty()) return
        db.withTransaction {
            covers.groupBy({ it.second }, { it.first }).forEach { (cover, sourceIds) ->
                sourceIds.chunked(SQL_CHUNK).forEach { trackDao.setCheckedCover(it, cover) }
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun <T, R> inParallel(items: List<T>, work: (T) -> R): List<R> = coroutineScope {
        val workers = io.limitedParallelism(WORKERS)
        items.map { async(workers) { work(it) } }.awaitAll()
    }

    private val PhoneCoverRow.place: String get() = "$volume/$folder"

    private companion object {
        const val WORKERS = 3
        const val AT_ONCE = 200
        const val SQL_CHUNK = 500
    }
}
