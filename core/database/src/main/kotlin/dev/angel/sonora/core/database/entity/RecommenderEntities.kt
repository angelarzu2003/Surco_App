package dev.angel.sonora.core.database.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Resultado del análisis de audio (tabla TrackFeatures del plan). [embedding]: 64 valores en float16. */
@Entity(
    tableName = "track_features",
    foreignKeys = [
        ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
class TrackFeaturesEntity(
    @PrimaryKey val trackId: Long,
    val bpm: Float,
    val beatStrength: Float,
    val musicalKey: Int,
    val major: Boolean,
    val keyConfidence: Float,
    val energy: Float,
    val loudnessLufs: Float?,
    val brightness: Float,
    val spectralCutoffHz: Float,
    val suspectedLossy: Boolean,
    val suspectedUpsampled: Boolean,
    val embedding: ByteArray,
    val version: Int,
    val analyzedAt: Long,
    /** Automix (v5): puntos de mezcla en ms; null si la pista no tiene estructura clara. */
    val mixInMs: Long? = null,
    val mixOutMs: Long? = null,
    val mixFadeMs: Long? = null,
)

/** Intentos fallidos de análisis por canción y versión (para no reintentar sin fin un archivo imposible). */
@Entity(
    tableName = "analysis_failures",
    foreignKeys = [
        ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class AnalysisFailureEntity(@PrimaryKey val trackId: Long, val version: Int, val attempts: Int, val lastAt: Long)

/** Grupo de gusto: centroide (float16) y peso. */
@Entity(tableName = "taste_clusters")
class TasteClusterEntity(@PrimaryKey val id: Int, val centroid: ByteArray, val weight: Float, val label: String, val updatedAt: Long)

@Entity(tableName = "taste_seeds", indices = [Index(value = ["kind", "value"], unique = true)])
data class TasteSeedEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val kind: String, val value: String)

/** Brazo del bandido multibrazo: distribución beta(alpha, beta) de la tasa de "no se saltó". */
@Entity(tableName = "bandit_arms")
data class BanditArmEntity(@PrimaryKey val arm: String, val alpha: Float, val beta: Float)

/** Última vez que se recomendó cada canción: con qué brazo y por qué ("Tus datos" lo explica). */
@Entity(
    tableName = "served_recommendations",
    foreignKeys = [
        ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class ServedRecommendationEntity(
    @PrimaryKey val trackId: Long,
    val arm: String,
    /** Motivo serializado: "cluster:Lo-fi", "similar:Título|Artista", "session", "artist:Nombre"… */
    val reason: String,
    val servedAt: Long,
)
