package dev.angel.sonora.core.domain.streaming

import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import kotlinx.coroutines.flow.Flow

/**
 * "Mejorar calidad": busca, canción por canción, una versión mejor que la que hay en el teléfono, y cuando se baja la pone
 * en su lugar y borra el archivo de antes (el usuario eligió la canción y la pantalla se lo dice).
 */
interface QualityImprover {
    val review: Flow<QualityReview>

    /** Las que tienen una versión mejor, también mientras se baja. */
    val songs: Flow<List<ImprovableSong>>

    /**
     * Las versiones de antes que no se borraron solas: Android quiere que lo acepte el usuario, la nueva no dura lo mismo, o
     * se cambiaron cuando la app todavía no las borraba.
     */
    val leftovers: Flow<List<Track>>

    /** Empieza la búsqueda o la sigue donde iba. Con [again] también repite las que no tenían nada mejor o se quedaron a medias. */
    suspend fun analyze(again: Boolean = false)

    /** Se detiene; lo que ya se buscó queda guardado. */
    suspend fun pause()

    /**
     * Con la app a la vista: sigue la búsqueda si el teléfono la cortó al salir. Con [newSongs], también si ya había terminado
     * y llegaron más canciones. Si se pausó, se queda en pausa.
     */
    suspend fun resume(newSongs: Boolean = false)

    /**
     * Baja la versión elegida de cada canción. Al terminar cada una, sus listas, su "Me gusta" y su historial pasan a la
     * versión nueva, y su archivo de antes se borra. Sigue aunque se salga de la pantalla.
     */
    fun improve(choices: Map<TrackId, QualityOption>)

    /** Cambia de versión las canciones conforme terminan de bajar y borra las de antes; se llama una vez, al abrir la app. */
    fun start()

    companion object {
        /** Abre la pantalla al tocar el aviso de que terminó la búsqueda. */
        const val LINK = "surco://mejorar-calidad"
    }
}

/** Cómo está la música del teléfono y por dónde va la búsqueda. */
data class QualityReview(
    /** Cuántas canciones hay de cada calidad. */
    val levels: Map<QualityLevel, Int>,
    /** Las que podrían mejorar (las que ya están sin pérdida, no). */
    val total: Int,
    /** De esas, las que ya se buscaron. */
    val reviewed: Int,
    val status: ReviewStatus,
    /** La que se busca en este momento. */
    val current: Track? = null,
) {
    val songs: Int get() = levels.values.sum()
    val finished: Boolean get() = total > 0 && reviewed >= total
}

enum class ReviewStatus {
    /** Sin empezar, en pausa o terminada. */
    STOPPED,

    RUNNING,

    /** Falta la red que necesita (Wi-Fi, si las descargas son solo con Wi-Fi). */
    WAITING_NETWORK,

    /** Las páginas dejaron de contestar: sigue sola en un rato. */
    RESTING,
}

/** Una canción con alguna versión mejor que la del teléfono. */
data class ImprovableSong(
    /** Con el formato de su archivo, también si es una descarga. */
    val track: Track,
    /** Una por calidad, de mejor a peor; nunca vacía. */
    val options: List<QualityOption>,
    /** Cómo va la que se pidió; null si todavía no se pide. */
    val version: VersionDownload? = null,
) {
    /** Todavía se puede pedir: no está bajando ni en espera. */
    val available: Boolean get() = version == null || version == VersionDownload.Failed

    /** La más alta que no pase de [limit] (null = sin límite). Si todas lo pasan, la que menos. */
    fun best(limit: QualityLevel? = null): QualityOption =
        options.firstOrNull { limit == null || it.candidate.quality >= limit } ?: options.last()
}

/** Sin pérdida ya no hay nada que ganar, y de una calidad desconocida no se sabe qué sería mejor. */
val QualityLevel.canImprove: Boolean get() = this == QualityLevel.HIGH || this == QualityLevel.STANDARD || this == QualityLevel.LOW
