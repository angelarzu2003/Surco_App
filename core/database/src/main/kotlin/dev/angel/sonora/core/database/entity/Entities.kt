package dev.angel.sonora.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["source", "sourceId"], unique = true),
        Index("artist"),
        Index("albumId"),
        Index("genre"),
        Index("folder"),
        Index("dateAdded"),
    ],
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    /** Id dentro de su fuente (para archivos locales, el _ID de MediaStore). */
    val sourceId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long?,
    val durationMs: Long,
    val trackNumber: Int?,
    val year: Int?,
    val genre: String?,
    val folder: String?,
    val mimeType: String?,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val sizeBytes: Long?,
    val artworkUri: String?,
    val dateAdded: Long,
    /** En qué memoria está el archivo, como la nombra MediaStore ("1234-abcd", una tarjeta SD); null si no se sabe. */
    val volume: String? = null,
    /** Su tarjeta SD no está puesta: no sale en la biblioteca, pero conserva su "Me gusta" y su lugar en las listas. */
    @ColumnInfo(defaultValue = "0") val away: Boolean = false,
)

/**
 * Índice de texto completo sobre [TrackEntity]; Room lo mantiene sincronizado con triggers.
 * unicode61 ignora acentos: "neon" encuentra "Neón".
 */
@Fts4(contentEntity = TrackEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "tracks_fts")
data class TrackFtsEntity(val title: String, val artist: String, val album: String)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val coverUri: String?,
    val createdAt: Long,
    val updatedAt: Long,
    /** Enlace de la lista de YouTube Music o Spotify de la que se importó (para mantenerla al día); null si es propia. */
    val sourceUrl: String? = null,
)

@Entity(
    tableName = "playlist_tracks",
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["playlistId", "position"]), Index("trackId")],
)
data class PlaylistTrackEntity(
    @PrimaryKey(autoGenerate = true) val entryId: Long = 0,
    val playlistId: Long,
    val trackId: Long,
    /** Posición fraccional: mover una canción solo reescribe esta fila. */
    val position: Double,
    val addedAt: Long,
)

/** Una canción que se quitó a mano de una lista importada por enlace: ponerla al día no la vuelve a traer. */
@Entity(
    tableName = "playlist_removed",
    primaryKeys = ["playlistId", "uri"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistRemovedEntity(val playlistId: Long, val uri: String)

@Entity(
    tableName = "play_events",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // (trackId, startedAt) cubre "Escuchado recientemente" (la última escucha de cada canción) sin leer las filas: con
    // 20 000 escuchas bajó de 10.5 a 6.2 ms. Empieza por trackId, así que también sirve a la clave foránea.
    indices = [Index("startedAt"), Index(value = ["trackId", "startedAt"])],
)
data class PlayEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: Long,
    val startedAt: Long,
    val listenedMs: Long,
    val fraction: Float,
    val endReason: String,
    val origin: String,
    val output: String,
)

@Entity(
    tableName = "feedback",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class FeedbackEntity(
    @PrimaryKey val trackId: Long,
    val type: String,
    val at: Long,
    /** Lugar en "Me gusta" si el usuario la movió; null = recién marcada, va arriba (las más nuevas primero). */
    val position: Double? = null,
) {
    companion object {
        const val LIKE = "LIKE"
        const val DISLIKE = "DISLIKE"
    }
}

@Entity(
    tableName = "downloads",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("state")],
)
data class DownloadEntity(
    @PrimaryKey val trackId: Long,
    /** QUEUED, RUNNING, DONE o FAILED. */
    val state: String,
    /** Nombre generado desde la fuente y el id; nunca el título. */
    val path: String?,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val mimeType: String?,
    val bitrateKbps: Int?,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val provider: String?,
    val error: String?,
    val createdAt: Long,
) {
    companion object {
        const val DONE = "DONE"
    }
}

/** Letra guardada para escucharla sin red. Sin letra ([found] = false) también se guarda, para no preguntar cada vez. */
@Entity(
    tableName = "lyrics",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class LyricsEntity(
    @PrimaryKey val trackId: Long,
    val synced: String?,
    val plain: String?,
    val instrumental: Boolean,
    val found: Boolean,
    val source: String,
    val fetchedAt: Long,
)

/**
 * Lo que el usuario adelantó (+) o atrasó (−) la letra de una canción. Aparte de [LyricsEntity]: esa se reescribe al buscar
 * la letra de nuevo, y la que viene en el archivo ni siquiera se guarda.
 */
@Entity(
    tableName = "lyrics_offsets",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class LyricsOffsetEntity(@PrimaryKey val trackId: Long, val offsetMs: Long)

/**
 * Lo que "Mejorar calidad" encontró para una canción. Vale mientras su archivo siga siendo de la misma calidad ([level]).
 * - [versions]: las mejores que la suya, en JSON y sin la dirección del audio, que caduca; null = no hay ninguna.
 * - [silent]: cuántas veces seguidas se quedó a medias porque alguna página no contestó; 0 = contestaron las que importan.
 * - [newTrackId]: la versión que se pidió bajar (puede ser la misma canción, en otro formato).
 * - [moved]: la nueva ya tomó su lugar en las listas; esta es la de antes y sigue en el teléfono hasta que se borre.
 * - [autoDelete]: con [moved], su archivo se borra solo en cuanto se pueda. false: hace falta que lo borre el usuario.
 */
@Entity(
    tableName = "quality_checks",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class QualityCheckEntity(
    @PrimaryKey val trackId: Long,
    val level: String,
    val checkedAt: Long,
    val versions: String?,
    val silent: Int = 0,
    val newTrackId: Long? = null,
    val moved: Boolean = false,
    @ColumnInfo(defaultValue = "0") val autoDelete: Boolean = false,
)

/** Una canción con su archivo descargado (si es una descarga) y lo que se sabe de sus versiones. */
data class QualityRow(
    @Embedded val track: TrackEntity,
    @Relation(parentColumn = "id", entityColumn = "trackId") val download: DownloadEntity?,
    @Relation(parentColumn = "id", entityColumn = "trackId") val check: QualityCheckEntity?,
)

/** Un intento de resolver audio con un proveedor; se guardan las últimas 24 h. */
@Entity(tableName = "provider_events", indices = [Index(value = ["provider", "at"])])
data class ProviderEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val provider: String,
    val at: Long,
    val success: Boolean,
    val latencyMs: Long,
    val error: String?,
)

data class DownloadWithTrack(
    @Embedded val download: DownloadEntity,
    @Relation(parentColumn = "trackId", entityColumn = "id") val track: TrackEntity,
)

/** Cómo es el archivo de una canción descargada. */
data class FileFormat(val mimeType: String?, val bitrateKbps: Int?, val sampleRateHz: Int?, val bitDepth: Int?, val sizeBytes: Long?)

/** Fila de canción con su estado de "Me gusta" y, si está descargada, cómo es su archivo ([file]). */
data class TrackRow(
    @Embedded val track: TrackEntity,
    @ColumnInfo(name = "liked") val liked: Boolean,
    @ColumnInfo(name = "downloaded") val downloaded: Boolean,
    @Embedded(prefix = "file_") val file: FileFormat?,
)

data class PlaylistEntryRow(
    @Embedded val track: TrackEntity,
    @ColumnInfo(name = "liked") val liked: Boolean,
    @ColumnInfo(name = "downloaded") val downloaded: Boolean,
    @Embedded(prefix = "file_") val file: FileFormat?,
    @ColumnInfo(name = "entryId") val entryId: Long,
    @ColumnInfo(name = "position") val position: Double,
)

data class PlaylistWithCount(@Embedded val playlist: PlaylistEntity, @ColumnInfo(name = "trackCount") val trackCount: Int)

data class PlaylistArtwork(val playlistId: Long, val artworkUri: String)

data class PlaylistTrackRef(val playlistId: Long, val trackId: Long)

data class EntryPosition(val entryId: Long, val position: Double)

data class LocalTrackRow(
    val id: Long,
    val sourceId: String,
    val uri: String,
    val folder: String?,
    val sizeBytes: Long?,
    val durationMs: Long,
    val volume: String?,
    val artworkUri: String?,
)

/**
 * Una canción que da Android y su portada de ahora. [decided]: la portada la puso "Buscar carátulas", y no se toca. [renamed]: el
 * nombre no es el del archivo, sino uno corregido.
 */
data class PhoneCoverRow(
    val sourceId: String,
    val uri: String,
    val albumId: Long?,
    val artist: String,
    val album: String,
    val folder: String?,
    val volume: String?,
    val artworkUri: String?,
    val decided: Boolean,
    val renamed: Boolean,
)

data class SourceIdPair(val id: Long, val sourceId: String)

/** Cómo se llama una canción (lo que se compara al buscar). */
data class TrackNames(val title: String, val artist: String, val album: String)

/**
 * Lo que "Buscar carátulas" decidió para un archivo del teléfono ([sourceId] de MediaStore). Sobrevive a los
 * reescaneos, que vuelven a escribir la fila de la canción.
 * - [artworkUri]: la carátula guardada en el teléfono; null = no encontró ninguna, y vale la que ya tenía si es una portada de
 *   verdad (ver PhoneCoverCheck en :core:data).
 * - [found]: se reconoció en un catálogo (si no, [artworkUri] es la imagen que trae el propio archivo).
 * - [title], [artist], [album]: el nombre original, para archivos sin etiquetas ("y2mate.com - caravan_palace…");
 *   null = el del archivo.
 * - [version]: con qué versión de la búsqueda se revisó; las de una versión anterior se revisan de nuevo.
 * - [userEdited]: el nombre lo escribió el usuario ("Editar datos…"); la búsqueda puede cambiar la portada, no el nombre.
 */
@Entity(tableName = "artwork_overrides")
data class ArtworkOverrideEntity(
    @PrimaryKey val sourceId: String,
    val artworkUri: String?,
    val checkedAt: Long,
    @ColumnInfo(defaultValue = "0") val found: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @ColumnInfo(defaultValue = "0") val version: Int = 0,
    /** El usuario escribió el nombre a mano: "Buscar carátulas" no lo cambia. */
    @ColumnInfo(defaultValue = "0") val userEdited: Boolean = false,
)

/** Lo que hace falta para buscar la carátula de una canción del teléfono. */
data class ArtworkTarget(
    val sourceId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    /** Carpeta relativa ("Music/Lote/"): sin etiquetas, Android usa su nombre como "álbum". */
    val folder: String?,
    val durationMs: Long,
    /** La portada que tiene ahora. */
    val artworkUri: String?,
)

data class AlbumRow(val id: Long, val title: String, val artist: String, val trackCount: Int, val year: Int?, val artworkUri: String?)

data class ArtistRow(val name: String, val trackCount: Int, val albumCount: Int, val artworkUri: String?)

data class GroupRow(val name: String, val trackCount: Int, val artworkUri: String?)

/** La tabla del antiguo "Acceso rápido" (ADR 0031): hoy guarda los artistas bloqueados ([key] = "hidden:artist:Joji"). */
@Entity(tableName = "quick_access_pins")
data class QuickAccessPinEntity(@PrimaryKey val key: String, val pinnedAt: Long)
