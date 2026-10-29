package dev.angel.sonora.core.data.library

import androidx.room.withTransaction
import dev.angel.sonora.core.database.SonoraDatabase
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.TrackSource
import javax.inject.Inject

/**
 * Deja la tabla de canciones locales igual a lo que hay en el teléfono, en una sola transacción:
 * conserva los ids de las que ya estaban (así no se pierden listas ni historial), agrega las nuevas
 * y borra las que ya no existen.
 */
class LocalTrackSync @Inject constructor(private val db: SonoraDatabase, private val trackDao: TrackDao) {
    suspend fun replace(scanned: List<TrackEntity>): ScanState.Done = db.withTransaction {
        val source = TrackSource.LOCAL.key
        val existing = trackDao.idsForSource(source).associate { it.sourceId to it.id }
        // La carátula que eligió "Buscar carátulas" gana a la de MediaStore (null = la de Sonora), y el nombre original
        // que encontró, al del archivo.
        val overrides = trackDao.artworkOverrides().associateBy { it.sourceId }
        val withIds = scanned.map { track ->
            val override = overrides[track.sourceId]
            track.copy(
                id = existing[track.sourceId] ?: 0,
                artworkUri = if (override != null) override.artworkUri else track.artworkUri,
                title = override?.title ?: track.title,
                artist = override?.artist ?: track.artist,
                album = override?.album ?: track.album,
            )
        }
        withIds.chunked(SQL_CHUNK).forEach { trackDao.upsert(it) }

        val keep = scanned.mapTo(HashSet()) { it.sourceId }
        val removed = existing.filterKeys { it !in keep }.values.toList()
        removed.chunked(SQL_CHUNK).forEach { trackDao.deleteByIds(it) }

        ScanState.Done(trackCount = scanned.size, added = withIds.count { it.id == 0L }, removed = removed.size)
    }

    companion object {
        private const val SQL_CHUNK = 500

        /**
         * Android reporta los .opus como "audio/ogg", igual que Vorbis; la extensión desempata.
         */
        fun refineMimeType(mimeType: String?, displayName: String?): String? =
            if (mimeType == "audio/ogg" && displayName?.endsWith(".opus", ignoreCase = true) == true) "audio/opus" else mimeType

        /** Una carpeta excluida también excluye sus subcarpetas. */
        fun isExcluded(folder: String?, excluded: Set<String>): Boolean = folder != null && excluded.any { folder.startsWith(it) }

        fun foldersOf(tracks: List<TrackEntity>): List<FolderSummary> = tracks
            .filter { it.folder != null }
            .groupBy { it.folder!! }
            .map { (path, items) -> FolderSummary(path, items.size, items.firstNotNullOfOrNull { it.artworkUri }) }
            .sortedBy { it.path.lowercase() }
    }
}
