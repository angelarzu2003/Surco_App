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

    /** Las descargas completas a las que les falta algún dato de su formato (de las que tienen pérdida, solo sus kbps). */
    @Transaction
    @Query(
        """
        SELECT t.* FROM tracks t
        JOIN downloads d ON d.trackId = t.id AND d.state = 'DONE'
        WHERE d.mimeType IS NULL OR d.bitrateKbps IS NULL
            OR (d.mimeType LIKE '%flac%' AND (d.bitDepth IS NULL OR d.sampleRateHz IS NULL))
        """,
    )
    suspend fun withoutFormat(): List<QualityRow>

    @Upsert
    suspend fun upsert(check: QualityCheckEntity)

    /** Mientras se buscaba, la canción pudo borrarse (no se guarda nada) o pudo pedirse una versión (eso no se pierde). */
    @Transaction
    suspend fun save(check: QualityCheckEntity) {
        val now = song(check.trackId) ?: return
        val asked = now.check?.takeIf { it.newTrackId != null && it.level == check.level }
        upsert(
            if (asked == null) {
                check
            } else {
                check.copy(newTrackId = asked.newTrackId, moved = asked.moved, autoDelete = asked.autoDelete)
            },
        )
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
     * nombre y álbum. El archivo de antes queda por borrar ([observeReplaced]).
     */
    @Transaction
    suspend fun replace(old: Long, check: QualityCheckEntity) {
        val before = track(old) ?: return
        val after = track(check.trackId) ?: return
        handOver(old, after.id)
        // Sin artista, el nombre del archivo no dice mucho: se queda el que trae la nueva.
        if (before.artist.isNotEmpty()) update(after.named(before))
        upsert(check)
        followMoved(old, after.id)
        markMoved(old)
    }

    /** Las listas, los "Me gusta", el historial y la letra de [old] pasan a [new]. */
    @Transaction
    suspend fun handOver(old: Long, new: Long) {
        rememberRemoved(old)
        leaveSharedLists(old, new)
        moveLists(old, new)
        copyFeedback(old, new)
        forgetFeedback(old)
        moveHistory(old, new)
        copyLyrics(old, new)
        copyLyricsOffset(old, new)
    }

    /** Las que ya tienen otra en su lugar y cuyo archivo se borra solo. */
    @Query("SELECT * FROM quality_checks WHERE moved = 1 AND autoDelete = 1")
    fun observeReplaced(): Flow<List<QualityCheckEntity>>

    /** Android quiere que el usuario acepte borrar su archivo: queda en sus manos. */
    @Query("UPDATE quality_checks SET autoDelete = 0 WHERE trackId = :old")
    suspend fun leaveToUser(old: Long)

    /** Ya no queda nada de ella en el teléfono: si se vuelve a descargar, es una canción más. */
    @Query("DELETE FROM quality_checks WHERE trackId = :trackId")
    suspend fun forget(trackId: Long)

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun track(id: Long): TrackEntity?

    @Query("UPDATE tracks SET durationMs = :durationMs WHERE id = :id")
    suspend fun saveDuration(id: Long, durationMs: Long)

    @Update
    suspend fun update(track: TrackEntity)

    @Query("UPDATE quality_checks SET moved = 1, autoDelete = 1 WHERE trackId = :old")
    suspend fun markMoved(old: Long)

    /** [new] mejoró a una que ya había mejorado a otra: la primera también es la de antes de [new]. */
    @Query("UPDATE quality_checks SET newTrackId = :new WHERE newTrackId = :old AND moved = 1")
    suspend fun followMoved(old: Long, new: Long)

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

    /** Es la misma grabación: la letra guardada sirve igual, sin internet… */
    @Query(
        "INSERT OR IGNORE INTO lyrics (trackId, synced, plain, instrumental, found, source, fetchedAt) " +
            "SELECT :new, synced, plain, instrumental, found, source, fetchedAt FROM lyrics WHERE trackId = :old",
    )
    suspend fun copyLyrics(old: Long, new: Long)

    /** …y con el tiempo que le puso el usuario. */
    @Query("INSERT OR IGNORE INTO lyrics_offsets (trackId, offsetMs) SELECT :new, offsetMs FROM lyrics_offsets WHERE trackId = :old")
    suspend fun copyLyricsOffset(old: Long, new: Long)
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
