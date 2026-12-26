package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.streaming.Downloader
import dev.angel.sonora.core.domain.streaming.QualityOption
import javax.inject.Inject
import javax.inject.Singleton

/** Pide la versión elegida y, cuando su archivo está completo, la pone en el lugar de la de antes ([ReplacedFiles] la borra). */
@Singleton
class VersionSwapper @Inject constructor(
    private val dao: QualityDao,
    private val remotes: RemoteTrackRepository,
    private val downloader: Downloader,
) {
    /** Que falle una no detiene las demás. */
    suspend fun request(choices: Map<TrackId, QualityOption>) {
        choices.forEach { (id, option) -> nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) { request(id, option) } }
    }

    private suspend fun request(id: TrackId, option: QualityOption) {
        val saved = option.remote?.let { remotes.upsert(listOf(it)) }?.firstOrNull() ?: return
        dao.request(id.value, saved.id.value)
        // Si ya estaba descargada así de bien, no se baja de nuevo: [watch] la pone en su lugar.
        val ready = dao.song(saved.id.value)?.toSong()?.takeIf { it.track.downloaded }
        if (ready == null || ready.level > option.candidate.quality) downloader.enqueue(listOf(saved), preferred = option.candidate)
    }

    /** No termina: atiende cada descarga que se completa. */
    suspend fun watch() {
        dao.observeReady().keepTrying(ErrorCode.LIBRARY_BETTER_VERSION).collect { ready ->
            ready.forEach { check -> nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) { swap(check) } }
        }
    }

    private suspend fun swap(check: QualityCheckEntity) {
        val new = check.newTrackId?.let { dao.song(it) }?.toSong() ?: return
        val before = QualityLevel.entries.firstOrNull { it.name == check.level } ?: return
        val better = new.level < before
        when {
            // La misma canción en otro formato: mientras no termine, su archivo sigue siendo el de antes.
            check.newTrackId == check.trackId -> if (better) dao.save(check.after(new))

            better -> dao.replace(check.trackId, check.after(new))

            // Bajó, pero no salió mejor que la que ya había: se queda la de antes.
            else -> dao.request(check.trackId, null)
        }
    }

    /** Lo que se sabe de la nueva: lo mejor que ella que ya se había encontrado. No hace falta buscarla otra vez. */
    private fun QualityCheckEntity.after(new: QualitySong) = QualityCheckEntity(
        trackId = new.track.id.value,
        level = new.level.name,
        checkedAt = checkedAt,
        versions = SavedVersions.encode(SavedVersions.decode(versions).filter { it.candidate.quality < new.level }),
    )
}
