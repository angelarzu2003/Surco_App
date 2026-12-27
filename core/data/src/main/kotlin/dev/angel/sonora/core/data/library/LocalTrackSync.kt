package dev.angel.sonora.core.data.library

import androidx.room.withTransaction
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.LocalTrackRow
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.TrackSource
import javax.inject.Inject

/**
 * Deja la tabla de canciones locales igual a lo que hay en el teléfono, en una sola transacción:
 * conserva los ids de las que ya estaban (así no se pierden listas ni historial), agrega las nuevas
 * y borra las que ya no existen. El mismo archivo visto por otra vía (antes por el permiso de Android, ahora por una
 * carpeta elegida) se reconoce por su carpeta y su tamaño: sigue siendo la misma canción para las listas y el historial.
 *
 * [unreachable]: canciones que no se pudieron ver esta vez pero no desaparecieron (sin permiso por el momento o en una
 * carpeta sin acceso): se conservan. [away]: tarjetas SD que se sacaron hace poco ([MemoryCards]); lo suyo se conserva
 * también, pero fuera de la biblioteca. La portada que ya se revisó ([PhoneCoverCheck]) se conserva si el archivo es el mismo.
 */
class LocalTrackSync @Inject constructor(private val db: SonoraDatabase, private val trackDao: TrackDao) {
    suspend fun replace(
        scanned: List<TrackEntity>,
        away: Set<String> = emptySet(),
        unreachable: (uri: String) -> Boolean = { false },
    ): ScanState.Done = db.withTransaction { sync(scanned, away, unreachable) }

    private suspend fun sync(scanned: List<TrackEntity>, away: Set<String>, unreachable: (uri: String) -> Boolean): ScanState.Done {
        val source = TrackSource.LOCAL.key
        val rows = trackDao.localRows(source)
        val existing = rows.associateBy { it.sourceId }
        val unchanged = scanned.filter { existing[it.sourceId]?.sizeBytes == it.sizeBytes }.mapTo(HashSet()) { it.sourceId }
        val seen = scanned.mapTo(HashSet()) { it.sourceId }
        val (onAwayCard, missing) = rows.filter { it.sourceId !in seen && !unreachable(it.uri) }.partition { it.volume in away }
        onAwayCard.map { it.id }.chunked(SQL_CHUNK).forEach { trackDao.markAway(it) }
        val movable = missing.filter { it.folder != null && it.sizeBytes != null }
            .groupByTo(HashMap()) { signature(it.folder, it.sizeBytes) }
            .mapValues { it.value.toMutableList() }
        val moved = HashSet<Long>()
        val overrides = trackDao.artworkOverrides().associateBy { it.sourceId }
        val withIds = scanned.map { it.withShortNames() }.map { track ->
            val previous = if (track.sourceId in existing) null else movable[signature(track.folder, track.sizeBytes)]?.takeSamePath(track)
            previous?.let { moved += it.id }
            val inherited = previous?.let { overrides[it.sourceId] }
            inherited?.let { trackDao.upsertArtworkOverride(it.copy(sourceId = track.sourceId)) }
            val row = existing[track.sourceId]
            track.withCheckedCover(row, unchanged)
                .withOverride(overrides[track.sourceId] ?: inherited)
                .copy(id = row?.id ?: previous?.id ?: 0)
        }
        withIds.chunked(SQL_CHUNK).forEach { trackDao.upsert(it) }

        val removed = missing.map { it.id }.filterNot { it in moved }
        removed.chunked(SQL_CHUNK).forEach { trackDao.deleteByIds(it) }

        return ScanState.Done(trackCount = scanned.size, added = withIds.count { it.id == 0L }, removed = removed.size)
    }

    private fun TrackEntity.withShortNames(): TrackEntity =
        copy(title = title.shortName(), artist = artist.shortName(), album = album.shortName(), genre = genre?.shortName())

    /** La que ya se revisó, si ni su archivo ni el de la canción que la presta cambiaron. */
    private fun TrackEntity.withCheckedCover(row: LocalTrackRow?, unchanged: Set<String>): TrackEntity {
        if (row == null || sourceId !in unchanged || !PhoneCover.isUnchecked(artworkUri)) return this
        val checked = row.artworkUri == null || PhoneCover.ownerOf(row.artworkUri)?.let { it in unchanged } == true
        return if (checked) copy(artworkUri = row.artworkUri) else this
    }

    /**
     * La carátula de "Buscar carátulas" gana a la del archivo (null = la de Sonora), y también el nombre original que encontró.
     * Al corregir solo el nombre queda anotada la de Android sin revisar: ahí vale la del archivo.
     */
    private fun TrackEntity.withOverride(override: ArtworkOverrideEntity?): TrackEntity = if (override == null) {
        this
    } else {
        copy(
            artworkUri = if (PhoneCover.isUnchecked(override.artworkUri)) artworkUri else override.artworkUri,
            title = override.title ?: title,
            artist = override.artist ?: artist,
            album = override.album ?: album,
        )
    }

    /**
     * Por la misma vía, uno borrado y otro nuevo del mismo tamaño en la misma carpeta solo son el mismo archivo si además
     * duran lo mismo: pasa al volver a poner una tarjeta SD, que Android puede numerar de nuevo.
     */
    private fun MutableList<LocalTrackRow>.takeSamePath(track: TrackEntity): LocalTrackRow? = firstOrNull {
        val sameCard = it.volume != null && it.volume == track.volume
        isMediaStore(it.uri) != isMediaStore(track.uri) || (sameCard && it.durationMs == track.durationMs)
    }?.also(::remove)

    /** Lo ya guardado de cada archivo, para no volver a leer los que no cambiaron. */
    suspend fun known(): Map<String, TrackEntity> = trackDao.entitiesForSource(TrackSource.LOCAL.key).associateBy { it.sourceId }

    /** Las memorias donde hay canciones guardadas (ver [TrackEntity.volume]). */
    suspend fun volumes(): Set<String> = trackDao.localVolumes().toSet()

    companion object {
        private const val SQL_CHUNK = 500
        private const val MAX_AAC_KBPS = 330
        private val MP4_AUDIO = setOf("audio/mp4", "audio/m4a", "audio/x-m4a")

        private fun signature(folder: String?, sizeBytes: Long?) = "$folder|$sizeBytes"

        fun isMediaStore(uri: String) = uri.startsWith("content://media/")

        /** El mismo archivo visto por las dos vías cuenta una vez: se queda el de [phone] (conserva su carátula de álbum). */
        fun merge(phone: List<TrackEntity>, folders: List<TrackEntity>): List<TrackEntity> {
            val fromPhone = phone.mapTo(HashSet()) { signature(it.folder, it.sizeBytes) }
            return phone + folders.filterNot { signature(it.folder, it.sizeBytes) in fromPhone }
        }

        /**
         * Android reporta los .opus como "audio/ogg", igual que Vorbis: la extensión desempata. Y un ALAC como "audio/mp4",
         * igual que AAC: lo delatan sus bits (un audio con pérdida no tiene) y que pesa más de lo que da un AAC.
         */
        fun refineMimeType(mimeType: String?, displayName: String?, bitDepth: Int?, bitrateKbps: Int?): String? = when {
            mimeType == "audio/ogg" && displayName?.endsWith(".opus", ignoreCase = true) == true -> "audio/opus"
            mimeType in MP4_AUDIO && (bitDepth ?: 0) > 0 && (bitrateKbps ?: 0) > MAX_AAC_KBPS -> "audio/alac"
            else -> mimeType
        }

        /** Una carpeta excluida también excluye sus subcarpetas. */
        fun isExcluded(folder: String?, excluded: Set<String>): Boolean = folder != null && excluded.any { folder.startsWith(it) }

        fun foldersOf(tracks: List<TrackEntity>): List<FolderSummary> = tracks
            .filter { it.folder != null }
            .groupBy { it.folder!! }
            .map { (path, items) -> FolderSummary(path, items.size, items.firstNotNullOfOrNull { it.artworkUri }) }
            .sortedBy { it.path.lowercase() }
    }
}
