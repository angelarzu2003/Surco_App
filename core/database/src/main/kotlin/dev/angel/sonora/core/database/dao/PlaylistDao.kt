package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.angel.sonora.core.database.TrackQueries.DOWNLOADED
import dev.angel.sonora.core.database.entity.EntryPosition
import dev.angel.sonora.core.database.entity.PlaylistArtwork
import dev.angel.sonora.core.database.entity.PlaylistEntity
import dev.angel.sonora.core.database.entity.PlaylistEntryRow
import dev.angel.sonora.core.database.entity.PlaylistRemovedEntity
import dev.angel.sonora.core.database.entity.PlaylistTrackEntity
import dev.angel.sonora.core.database.entity.PlaylistTrackRef
import dev.angel.sonora.core.database.entity.PlaylistWithCount
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Query(
        """
        SELECT p.*, (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlistId = p.id) AS trackCount
        FROM playlists p ORDER BY p.updatedAt DESC, p.id DESC
        """,
    )
    fun observePlaylists(): Flow<List<PlaylistWithCount>>

    @Query(
        """
        SELECT p.*, (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlistId = p.id) AS trackCount
        FROM playlists p WHERE p.id = :id
        """,
    )
    fun observePlaylist(id: Long): Flow<PlaylistWithCount?>

    @Query(
        """
        SELECT p.*, (SELECT COUNT(*) FROM playlist_tracks pt WHERE pt.playlistId = p.id) AS trackCount
        FROM playlists p WHERE p.name LIKE :pattern ESCAPE '\' ORDER BY p.name COLLATE NOCASE
        """,
    )
    suspend fun searchByName(pattern: String): List<PlaylistWithCount>

    /** Qué listas tienen alguna de estas canciones (la búsqueda muestra la lista y, debajo, la canción). */
    @Query("SELECT DISTINCT playlistId, trackId FROM playlist_tracks WHERE trackId IN (:trackIds)")
    suspend fun playlistsContaining(trackIds: List<Long>): List<PlaylistTrackRef>

    /** Una portada por álbum, en el orden de la lista; el repositorio toma las 4 primeras. */
    @Query(
        """
        SELECT pt.playlistId AS playlistId, t.artworkUri AS artworkUri
        FROM playlist_tracks pt JOIN tracks t ON t.id = pt.trackId
        WHERE t.artworkUri IS NOT NULL
        GROUP BY pt.playlistId, t.artworkUri
        ORDER BY pt.playlistId, MIN(pt.position)
        """,
    )
    fun observeArtwork(): Flow<List<PlaylistArtwork>>

    @Query(
        """
        SELECT t.*, COALESCE(f.type = 'LIKE', 0) AS liked, $DOWNLOADED, pt.entryId AS entryId, pt.position AS position
        FROM playlist_tracks pt
        JOIN tracks t ON t.id = pt.trackId
        LEFT JOIN feedback f ON f.trackId = t.id
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position
        """,
    )
    fun observeEntries(playlistId: Long): Flow<List<PlaylistEntryRow>>

    @Query(
        """
        SELECT t.*, COALESCE(f.type = 'LIKE', 0) AS liked, $DOWNLOADED, pt.entryId AS entryId, pt.position AS position
        FROM playlist_tracks pt
        JOIN tracks t ON t.id = pt.trackId
        LEFT JOIN feedback f ON f.trackId = t.id
        WHERE pt.playlistId = :playlistId
        ORDER BY pt.position
        """,
    )
    suspend fun getEntries(playlistId: Long): List<PlaylistEntryRow>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun getPlaylist(id: Long): PlaylistEntity?

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    /** Para "Deshacer": vuelve a insertar con el mismo id. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restorePlaylist(playlist: PlaylistEntity)

    @Query("UPDATE playlists SET name = :name, description = :description, updatedAt = :now WHERE id = :id")
    suspend fun updatePlaylist(id: Long, name: String, description: String, now: Long)

    @Query("UPDATE playlists SET sourceUrl = :sourceUrl WHERE id = :id")
    suspend fun updateSource(id: Long, sourceUrl: String?)

    @Query("UPDATE playlists SET coverUri = :coverUri, updatedAt = :now WHERE id = :id")
    suspend fun updateCover(id: Long, coverUri: String?, now: Long)

    @Query("UPDATE playlists SET updatedAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntries(entries: List<PlaylistTrackEntity>)

    @Query("SELECT MAX(position) FROM playlist_tracks WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Double?

    @Query("SELECT DISTINCT trackId FROM playlist_tracks WHERE playlistId = :playlistId AND trackId IN (:trackIds)")
    suspend fun existingTrackIds(playlistId: Long, trackIds: List<Long>): List<Long>

    @Query("SELECT entryId, position FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY position")
    suspend fun positions(playlistId: Long): List<EntryPosition>

    @Query("UPDATE playlist_tracks SET position = :position WHERE entryId = :entryId")
    suspend fun updatePosition(entryId: Long, position: Double)

    @Query("SELECT * FROM playlist_tracks WHERE entryId = :entryId")
    suspend fun getEntry(entryId: Long): PlaylistTrackEntity?

    @Query("DELETE FROM playlist_tracks WHERE entryId = :entryId")
    suspend fun deleteEntry(entryId: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRemoved(removed: List<PlaylistRemovedEntity>)

    @Query("SELECT uri FROM playlist_removed WHERE playlistId = :playlistId")
    suspend fun removedUris(playlistId: Long): List<String>

    /** Se volvieron a agregar a mano: ya no cuentan como quitadas. */
    @Query(
        "DELETE FROM playlist_removed WHERE playlistId = :playlistId " +
            "AND uri IN (SELECT uri FROM tracks WHERE id IN (:trackIds))",
    )
    suspend fun forgetRemoved(playlistId: Long, trackIds: List<Long>)
}
