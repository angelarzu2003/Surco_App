package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.data.library.AudioTagReader
import dev.angel.sonora.core.data.library.PhoneDeletion
import dev.angel.sonora.core.data.library.PhoneFiles
import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.playback.PlayQueue
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Borra el archivo de antes de cada canción que "Mejorar calidad" reemplazó: queda una sola vez, en su versión nueva. No se
 * puede deshacer, así que antes comprueba que la nueva esté completa en el teléfono y dure lo mismo, y espera a que el
 * reproductor suelte la de antes. Si algo no cuadra, el archivo se queda y se vuelve a mirar al abrir la app; si Android
 * quiere preguntarle al usuario, la pantalla ofrece borrarlo.
 */
@Singleton
class ReplacedFiles @Inject constructor(
    private val dao: QualityDao,
    private val tracks: TrackDao,
    private val downloads: DownloadStore,
    private val downloader: Downloader,
    private val queue: PlayQueue,
    private val phone: PhoneFiles,
    private val tags: AudioTagReader,
    private val diagnostics: Diagnostics,
) {
    /** Las que ya se atienden, cada una por su lado, y las que no cuadraron: no se repiten hasta volver a abrir la app. */
    private val started: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** No termina: atiende cada canción que se reemplaza y, al empezar, las que quedaron pendientes la última vez. */
    suspend fun watch() = coroutineScope {
        dao.observeReplaced().keepTrying(ErrorCode.LIBRARY_DELETE).collect { replaced ->
            replaced.map { it.trackId }.filter(started::add).forEach { id ->
                launch { nullOnFault(ErrorCode.LIBRARY_DELETE) { if (retire(id)) started -= id } }
            }
        }
    }

    /** false si no es seguro quedarse sin la de antes. Tampoco se le ofrece borrarla al usuario: puede ser la única buena. */
    private suspend fun retire(id: Long): Boolean {
        val new = releaseFromQueue(id)
        // Lo que se escuchó de la de antes mientras seguía puesta, o un "Me gusta".
        if (new != null) dao.handOver(id, new.track.id.value)
        val result = if (new == null) PhoneDeletion.CHANGED else delete(new.old)
        // También si el usuario se adelantó y ya la borró.
        if (result == PhoneDeletion.DONE || dao.track(id) == null) return true
        val asks = result == PhoneDeletion.ASKS
        if (asks) dao.leaveToUser(id)
        diagnostics.event(AREA, "un archivo de antes se queda: ${if (asks) "Android quiere preguntar" else "algo no cuadra"}")
        return asks
    }

    /**
     * Pone la nueva en la cola y vuelve cuando nadie usa la de antes. Si está puesta puede tardar horas, y mientras tanto la
     * nueva se pudo borrar (null) o mejorar otra vez: por eso se vuelve a mirar después de cada espera.
     */
    private suspend fun releaseFromQueue(id: Long): NewVersion? {
        var queued = TrackId(id)
        while (true) {
            val new = newVersionOf(id) ?: return null
            if (new.track.id == queued) return new
            queue.replace(queued, new.track)
            queued = new.track.id
        }
    }

    private class NewVersion(val old: Track, val track: Track)

    /** La que tomó el lugar de [id]; null si no es seguro quedarse solo con ella. */
    private suspend fun newVersionOf(id: Long): NewVersion? {
        val row = dao.song(id) ?: return null
        val old = row.toSong()
        val new = row.check?.newTrackId?.let { dao.song(it) }?.toSong() ?: return null
        val lasts = lengthOf(new.track) ?: return null
        val same = old.track.durationMs > 0 && abs(old.track.durationMs - lasts) <= SAME_LENGTH_MS
        return if (same && new.level < old.level) NewVersion(old.track, new.track) else null
    }

    /** Lo que dura según su propio archivo; null si no está, está vacío o no se puede leer. */
    private suspend fun lengthOf(track: Track): Long? {
        val file = downloads.file(track.id) ?: return null
        if (File(file.path).length() == 0L) return null
        // Las cifradas solo las abre el reproductor.
        val lasts = if (DownloadCipher.isEncrypted(file.path)) track.durationMs else tags.readFile(file.path, file.mimeType).durationMs
        return lasts.takeIf { it > 0 }
    }

    private suspend fun delete(old: Track): PhoneDeletion {
        if (old.isRemote) {
            downloader.remove(old)
            dao.forget(old.id.value)
            return PhoneDeletion.DONE
        }
        val result = phone.delete(old)
        // Sin esperar a que se vuelva a leer el teléfono: seguiría un rato en la biblioteca.
        if (result == PhoneDeletion.DONE) tracks.deleteByIds(listOf(old.id.value))
        return result
    }

    private companion object {
        const val AREA = "mejorar calidad"

        /** Al buscarla se aceptan 5 s de diferencia con lo que dice la página; el archivo puede variar un poco más. */
        val SAME_LENGTH_MS = 8.seconds.inWholeMilliseconds
    }
}
