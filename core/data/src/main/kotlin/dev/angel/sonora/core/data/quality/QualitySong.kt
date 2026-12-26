package dev.angel.sonora.core.data.quality

import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.database.entity.QualityRow
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.QualityOption

/** Una canción de la biblioteca como la ve "Mejorar calidad". [check]: lo que se sabe de ella; null si hay que buscarla. */
internal data class QualitySong(val track: Track, val level: QualityLevel, val check: QualityCheckEntity?) {

    /** Las versiones mejores que se le encontraron. */
    val options: List<QualityOption> by lazy { SavedVersions.decode(check?.versions) }

    /** Ya se buscó, ya se pidió una versión, o se quedó tantas veces a medias que se deja (otro día se puede repetir). */
    val reviewed: Boolean
        get() = check != null && (check.silent == 0 || check.silent >= MAX_SILENCES || check.newTrackId != null)

    companion object {
        const val MAX_SILENCES = 3
    }
}

internal fun QualityRow.toSong(): QualitySong {
    val file = download?.takeIf { it.state == DownloadEntity.DONE }
    val song = track.toDomain(liked = false, downloaded = file != null)
    // El formato de una descarga está en su descarga, no en la canción.
    val track = if (file == null) {
        song
    } else {
        song.copy(
            mimeType = file.mimeType,
            bitrateKbps = file.bitrateKbps,
            sampleRateHz = file.sampleRateHz,
            bitDepth = file.bitDepth,
            sizeBytes = file.downloadedBytes,
        )
    }
    val level = track.realQuality()
    // Con otro archivo (de otra calidad), lo que se había buscado ya no dice nada.
    return QualitySong(track, level, check?.takeIf { it.level == level.name })
}

/** Su calidad; si el archivo no dice sus kbps, se calculan con lo que pesa y lo que dura. */
private fun Track.realQuality(): QualityLevel = quality.takeIf { it != QualityLevel.UNKNOWN }
    ?: copy(bitrateKbps = QualityClassifier.estimateBitrateKbps(sizeBytes, durationMs)).quality

/** Las versiones de antes, borradas o no: la nueva ya está en su lugar y sigue descargada. */
internal fun List<QualitySong>.leftovers(): List<QualitySong> {
    val here = mapTo(HashSet()) { it.track.id.value }
    return filter { it.check?.moved == true && it.check.newTrackId in here }
}

/** Una vez cada canción: sin las versiones de antes de las que ya cambiaron. */
internal fun List<QualitySong>.withoutLeftovers(): List<QualitySong> = this - leftovers().toSet()
