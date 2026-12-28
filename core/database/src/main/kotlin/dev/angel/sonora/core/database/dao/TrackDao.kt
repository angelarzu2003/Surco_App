package dev.angel.sonora.core.database.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import dev.angel.sonora.core.database.TrackQueries.IN_LIBRARY
import dev.angel.sonora.core.database.TrackQueries.JOIN_FILE
import dev.angel.sonora.core.database.TrackQueries.ROW
import dev.angel.sonora.core.database.TrackQueries.UNCHECKED_COVERS
import dev.angel.sonora.core.database.entity.AlbumRow
import dev.angel.sonora.core.database.entity.ArtistRow
import dev.angel.sonora.core.database.entity.ArtworkOverrideEntity
import dev.angel.sonora.core.database.entity.ArtworkTarget
import dev.angel.sonora.core.database.entity.DownloadEntity
import dev.angel.sonora.core.database.entity.FeedbackEntity
import dev.angel.sonora.core.database.entity.GroupRow
import dev.angel.sonora.core.database.entity.LocalTrackRow
import dev.angel.sonora.core.database.entity.PhoneCoverRow
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.database.entity.SourceIdPair
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.database.entity.TrackNames
import dev.angel.sonora.core.database.entity.TrackRow
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {

    /** Lista filtrada y ordenada; la consulta la arma [dev.angel.sonora.core.database.TrackQueries]. */
    @RawQuery(observedEntities = [TrackEntity::class, FeedbackEntity::class, PlayEventEntity::class, DownloadEntity::class])
    fun observeRows(query: SupportSQLiteQuery): Flow<List<TrackRow>>

    /** La misma lista por páginas: con miles de canciones solo se lee lo que se ve. */
    @RawQuery(observedEntities = [TrackEntity::class, FeedbackEntity::class, PlayEventEntity::class, DownloadEntity::class])
    fun pageRows(query: SupportSQLiteQuery): PagingSource<Int, TrackRow>

    @Query(
        """
        SELECT $ROW FROM tracks t
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        WHERE t.id = :id
        """,
    )
    fun observeTrack(id: Long): Flow<TrackRow?>

    @Query(
        """
        SELECT $ROW FROM tracks t
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        WHERE t.id IN (:ids)
        """,
    )
    suspend fun getTracks(ids: List<Long>): List<TrackRow>

    @Query("SELECT COUNT(*) FROM tracks t WHERE $IN_LIBRARY")
    fun observeCount(): Flow<Int>

    /** Canciones de la biblioteca que se leen con el permiso "Música y audio" (MediaStore), no con una carpeta elegida. */
    @Query("SELECT COUNT(*) FROM tracks t WHERE t.uri LIKE 'content://media/%' AND $IN_LIBRARY")
    suspend fun phoneTrackCount(): Int

    /** Canciones en línea descargadas: cuentan en la biblioteca y ya traen la portada de su catálogo. */
    @Query("SELECT COUNT(*) FROM tracks t WHERE t.source != 'local' AND $IN_LIBRARY")
    suspend fun downloadedOnlineCount(): Int

    @Query(
        """
        SELECT albumId AS id, MIN(album) AS title, MIN(artist) AS artist, COUNT(*) AS trackCount,
               MAX(year) AS year, MAX(artworkUri) AS artworkUri
        FROM tracks t WHERE albumId IS NOT NULL AND $IN_LIBRARY
        GROUP BY albumId ORDER BY title COLLATE NOCASE
        """,
    )
    fun observeAlbums(): Flow<List<AlbumRow>>

    @Query(
        """
        SELECT albumId AS id, MIN(album) AS title, MIN(artist) AS artist, COUNT(*) AS trackCount,
               MAX(year) AS year, MAX(artworkUri) AS artworkUri
        FROM tracks WHERE albumId = :albumId
        GROUP BY albumId
        """,
    )
    fun observeAlbum(albumId: Long): Flow<AlbumRow?>

    @Query(
        """
        SELECT artist AS name, COUNT(*) AS trackCount, COUNT(DISTINCT albumId) AS albumCount,
               MAX(artworkUri) AS artworkUri
        FROM tracks t WHERE $IN_LIBRARY GROUP BY artist ORDER BY artist COLLATE NOCASE
        """,
    )
    fun observeArtists(): Flow<List<ArtistRow>>

    @Query(
        """
        SELECT genre AS name, COUNT(*) AS trackCount, MAX(artworkUri) AS artworkUri
        FROM tracks t WHERE genre IS NOT NULL AND genre != '' AND $IN_LIBRARY
        GROUP BY genre ORDER BY genre COLLATE NOCASE
        """,
    )
    fun observeGenres(): Flow<List<GroupRow>>

    @Query(
        """
        SELECT folder AS name, COUNT(*) AS trackCount, MAX(artworkUri) AS artworkUri
        FROM tracks t WHERE folder IS NOT NULL AND $IN_LIBRARY
        GROUP BY folder ORDER BY folder COLLATE NOCASE
        """,
    )
    fun observeFolders(): Flow<List<GroupRow>>

    @Query(
        """
        SELECT $ROW FROM tracks t
        JOIN (SELECT trackId, MAX(startedAt) AS lastPlayed FROM play_events GROUP BY trackId) e
            ON e.trackId = t.id
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        ORDER BY e.lastPlayed DESC LIMIT :limit
        """,
    )
    fun observeRecentlyPlayed(limit: Int): Flow<List<TrackRow>>

    @Query(
        """
        SELECT $ROW FROM tracks t
        JOIN (SELECT trackId, COUNT(*) AS plays FROM play_events
              WHERE fraction >= :minFraction GROUP BY trackId) e
            ON e.trackId = t.id
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        ORDER BY e.plays DESC, t.title COLLATE NOCASE LIMIT :limit
        """,
    )
    fun observeMostPlayed(limit: Int, minFraction: Float): Flow<List<TrackRow>>

    @Query(
        """
        SELECT $ROW FROM tracks t
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        WHERE $IN_LIBRARY
        ORDER BY t.dateAdded DESC LIMIT :limit
        """,
    )
    fun observeRecentlyAdded(limit: Int): Flow<List<TrackRow>>

    /** [match] es una expresión FTS ya saneada (ver FtsQuery en :core:data). */
    @Query(
        """
        SELECT $ROW FROM tracks t
        JOIN tracks_fts ON t.id = tracks_fts.rowid
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        WHERE tracks_fts MATCH :match AND ($IN_LIBRARY OR f.type = 'LIKE')
        ORDER BY t.title COLLATE NOCASE LIMIT :limit
        """,
    )
    suspend fun search(match: String, limit: Int): List<TrackRow>

    /** Los nombres de toda la biblioteca, para buscar lo que se parece a una palabra mal escrita. */
    @Query(
        """
        SELECT t.title, t.artist, t.album FROM tracks t
        LEFT JOIN feedback f ON f.trackId = t.id
        WHERE $IN_LIBRARY OR f.type = 'LIKE'
        """,
    )
    suspend fun names(): List<TrackNames>

    @Query("SELECT id, sourceId FROM tracks WHERE source = :source")
    suspend fun idsForSource(source: String): List<SourceIdPair>

    /** Lo necesario para reconocer el mismo archivo aunque ahora se llegue a él por otra vía. */
    @Query("SELECT id, sourceId, uri, folder, sizeBytes, durationMs, volume, artworkUri FROM tracks WHERE source = :source")
    suspend fun localRows(source: String): List<LocalTrackRow>

    /** Las memorias (del teléfono o tarjetas) donde hay canciones guardadas. */
    @Query("SELECT DISTINCT volume FROM tracks WHERE source = 'local' AND volume IS NOT NULL")
    suspend fun localVolumes(): List<String>

    /** Su tarjeta SD se sacó: fuera de la biblioteca hasta que vuelva (al volver a verla, el escaneo la escribe de nuevo). */
    @Query("UPDATE tracks SET away = 1 WHERE id IN (:ids)")
    suspend fun markAway(ids: List<Long>)

    /** Filas completas: un escaneo de carpetas reutiliza lo ya leído de los archivos que no cambiaron. */
    @Query("SELECT * FROM tracks WHERE source = :source")
    suspend fun entitiesForSource(source: String): List<TrackEntity>

    @Query("SELECT id, sourceId FROM tracks WHERE source = :source AND sourceId IN (:sourceIds)")
    suspend fun idsForSourceIds(source: String, sourceIds: List<String>): List<SourceIdPair>

    @Query(
        """
        SELECT $ROW FROM tracks t
        LEFT JOIN feedback f ON f.trackId = t.id
        $JOIN_FILE
        WHERE t.source = :source AND t.sourceId = :sourceId
        """,
    )
    suspend fun getBySource(source: String, sourceId: String): TrackRow?

    @Upsert
    suspend fun upsert(tracks: List<TrackEntity>)

    /** Todas las canciones del teléfono, en el orden de la biblioteca (por título). */
    @Query(
        "SELECT sourceId, uri, title, artist, album, folder, durationMs, artworkUri FROM tracks WHERE source = 'local' AND away = 0 " +
            "ORDER BY title COLLATE NOCASE, sourceId",
    )
    suspend fun artworkTargets(): List<ArtworkTarget>

    @Query("SELECT * FROM artwork_overrides")
    suspend fun artworkOverrides(): List<ArtworkOverrideEntity>

    @Query("SELECT * FROM artwork_overrides WHERE sourceId = :sourceId")
    suspend fun artworkOverride(sourceId: String): ArtworkOverrideEntity?

    @Upsert
    suspend fun upsertArtworkOverride(override: ArtworkOverrideEntity)

    @Query("UPDATE tracks SET artworkUri = :artworkUri WHERE source = 'local' AND sourceId = :sourceId")
    suspend fun setLocalArtwork(sourceId: String, artworkUri: String?)

    /** Le quita la portada que se había descargado. La que da Android se queda: de esa se encarga PhoneCoverCheck (:core:data). */
    @Query(
        "UPDATE tracks SET artworkUri = NULL WHERE source = 'local' AND sourceId = :sourceId " +
            "AND artworkUri NOT LIKE 'content://media/%'",
    )
    suspend fun dropSavedArtwork(sourceId: String)

    /** ¿Queda alguna portada de Android sin revisar? */
    @Query("SELECT EXISTS(SELECT 1 FROM tracks WHERE source = 'local' AND away = 0 AND artworkUri LIKE '$UNCHECKED_COVERS%')")
    suspend fun hasUncheckedCovers(): Boolean

    /** La música que da Android, por álbum, con lo necesario para saber si su portada es de verdad una portada. */
    @Query(
        """
        SELECT t.sourceId, t.uri, t.albumId, t.artist, t.album, t.folder, t.volume, t.artworkUri,
               COALESCE(o.artworkUri NOT LIKE '$UNCHECKED_COVERS%', 0) AS decided,
               o.title IS NOT NULL AS renamed
        FROM tracks t LEFT JOIN artwork_overrides o ON o.sourceId = t.sourceId
        WHERE t.source = 'local' AND t.away = 0 AND t.uri LIKE 'content://media/%'
        ORDER BY t.albumId, COALESCE(t.trackNumber, 0), t.id
        """,
    )
    suspend fun phoneCovers(): List<PhoneCoverRow>

    /** La portada ya revisada de esas canciones. Si mientras tanto se les puso otra ("Buscar carátulas"), esa se queda. */
    @Query(
        "UPDATE tracks SET artworkUri = :artworkUri WHERE source = 'local' AND sourceId IN (:sourceIds) " +
            "AND (artworkUri IS NULL OR artworkUri LIKE '$UNCHECKED_COVERS%')",
    )
    suspend fun setCheckedCover(sourceIds: List<String>, artworkUri: String?)

    @Query("UPDATE tracks SET artworkUri = :artworkUri WHERE id = :id AND artworkUri IS NULL")
    suspend fun setMissingArtwork(id: Long, artworkUri: String)

    /** [album] null deja el que tenía. */
    @Query(
        "UPDATE tracks SET title = :title, artist = :artist, album = COALESCE(:album, album) " +
            "WHERE source = 'local' AND sourceId = :sourceId",
    )
    suspend fun renameLocal(sourceId: String, title: String, artist: String, album: String?)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** Pistas en línea que solo se abrieron: sin escuchas, listas, "Me gusta" ni descarga, y fuera de [keep]. */
    @Query(
        """
        DELETE FROM tracks WHERE source != 'local' AND dateAdded < :before
          AND id NOT IN (:keep)
          AND id NOT IN (SELECT trackId FROM play_events)
          AND id NOT IN (SELECT trackId FROM playlist_tracks)
          AND id NOT IN (SELECT trackId FROM feedback)
          AND id NOT IN (SELECT trackId FROM downloads)
        """,
    )
    suspend fun deleteOrphanRemote(before: Long, keep: List<Long>): Int
}
