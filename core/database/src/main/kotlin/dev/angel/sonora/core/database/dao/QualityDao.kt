package dev.angel.sonora.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import dev.angel.sonora.core.database.TrackQueries.IN_LIBRARY
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.database.entity.QualityRow
import dev.angel.sonora.core.database.entity.TrackEntity
import kotlinx.coroutines.flow.Flow

/** "Mejorar calidad": lo que se encontró para cada canción y el cambio de la de antes por la nueva. */
@Dao
interface QualityDao {

    @Transaction
    @Query("SELECT t.* FROM tracks t WHERE $IN_LIBRARY")
    fun observeSongs(): Flow<List<QualityRow>>

    @Transaction
    @Query("SELECT t.* FROM tracks t WHERE $IN_LIBRARY")
    suspend fun songs(): List<QualityRow>

    @Transaction
    @Query("SELECT * FROM tracks WHERE id = :trackId")
    suspend fun song(trackId: Long): QualityRow?

    @Upsert
    suspend fun upsert(check: QualityCheckEntity)

    /** Mientras se buscaba, la canción pudo borrarse (no se guarda nada) o pudo pedirse una versión (eso no se pierde). */
    @Transaction
    suspend fun save(check: QualityCheckEntity) {
        val now = song(check.trackId) ?: return
        val asked = now.check?.takeIf { it.newTrackId != null && it.level == check.level }
        upsert(if (asked == null) check else check.copy(newTrackId = asked.newTrackId, moved = asked.moved))
    }

    /** Se pidió bajar [newTrackId] para reemplazarla (null: ya no). */
    @Query("UPDATE quality_checks SET newTrackId = :newTrackId, moved = 0 WHERE trackId = :trackId")
    suspend fun request(trackId: Long, newTrackId: Long?)

    /** Las pedidas que ya tienen su archivo y todavía no toman su lugar. */
    @Query(
        """
        SELECT c.* FROM quality_checks c
        JOIN downloads d ON d.trackId = c.newTrackId AND d.state = 'DONE'
        WHERE c.moved = 0
        """,
    )
    fun observeReady(): Flow<List<QualityCheckEntity>>

    /** Para buscarlas otra vez: las que no tenían nada mejor… */
    @Query("DELETE FROM quality_checks WHERE versions IS NULL AND newTrackId IS NULL")
    suspend fun forgetWithoutVersions()

    /** …y las que se quedaron a medias, sin perder lo que ya se les encontró. */
    @Query("UPDATE quality_checks SET silent = 1 WHERE silent > 1 AND newTrackId IS NULL")
    suspend fun retryHalfway()

    /**
     * La canción nueva (la de [check]) toma el lugar de [old] en las listas, los "Me gusta" y el historial, con su mismo
     * nombre y álbum. La de antes solo queda marcada: su archivo es del usuario y no se toca.
     */
    @Transaction
    suspend fun replace(old: Long, check: QualityCheckEntity) {
        val before = track(old) ?: return
        val after = track(check.trackId) ?: return
        rememberRemoved(old)
        leaveSharedLists(old, after.id)
        moveLists(old, after.id)
        copyFeedback(old, after.id)
        forgetFeedback(old)
        moveHistory(old, after.id)
        // Sin artista, el nombre del archivo no dice mucho: se queda el que trae la nueva.
        if (before.artist.isNotEmpty()) update(after.named(before))
        upsert(check)
        markMoved(old)
    }

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun track(id: Long): TrackEntity?

    @Query("UPDATE tracks SET durationMs = :durationMs WHERE id = :id")
    suspend fun saveDuration(id: Long, durationMs: Long)

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE quality_checks SET moved = 1 WHERE trackId = :old")
    suspend fun markMoved(old: Long)

    /** Ponerse al día con el enlace de una lista importada no debe traer de nuevo la versión de antes. */
    @Query(
        """
        INSERT OR IGNORE INTO playlist_removed (playlistId, uri)
        SELECT DISTINCT p.id, t.uri FROM playlist_tracks e
        JOIN playlists p ON p.id = e.playlistId AND p.sourceUrl IS NOT NULL
        JOIN tracks t ON t.id = e.trackId
        WHERE e.trackId = :old
        """,
    )
    suspend fun rememberRemoved(old: Long)

    /** Donde la nueva ya estaba, no se repite. */
    @Query(
        "DELETE FROM playlist_tracks WHERE trackId = :old AND playlistId IN (SELECT playlistId FROM playlist_tracks WHERE trackId = :new)",
    )
    suspend fun leaveSharedLists(old: Long, new: Long)

    @Query("UPDATE playlist_tracks SET trackId = :new WHERE trackId = :old")
    suspend fun moveLists(old: Long, new: Long)

    @Query(
        "INSERT OR IGNORE INTO feedback (trackId, type, at, position) " +
            "SELECT :new, type, at, position FROM feedback WHERE trackId = :old",
    )
    suspend fun copyFeedback(old: Long, new: Long)

    @Query("DELETE FROM feedback WHERE trackId = :old")
    suspend fun forgetFeedback(old: Long)

    @Query("UPDATE play_events SET trackId = :new WHERE trackId = :old")
    suspend fun moveHistory(old: Long, new: Long)
}

/** Con el nombre y el lugar (álbum, número, género) que la canción tenía en la biblioteca. */
private fun TrackEntity.named(before: TrackEntity) = copy(
    title = before.title,
    artist = before.artist,
    album = before.album,
    albumId = before.albumId,
    trackNumber = before.trackNumber,
    year = before.year ?: year,
    genre = before.genre ?: genre,
)
