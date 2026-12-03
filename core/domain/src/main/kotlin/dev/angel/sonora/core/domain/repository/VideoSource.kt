package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.DownloadedVideo
import dev.angel.sonora.core.domain.model.SkipSegment
import dev.angel.sonora.core.domain.model.VideoDetails
import dev.angel.sonora.core.domain.model.VideoDownloadRequest
import dev.angel.sonora.core.domain.model.VideoPage
import dev.angel.sonora.core.domain.model.VideoResult
import dev.angel.sonora.core.domain.model.VideoText
import dev.angel.sonora.core.domain.model.WatchedVideo
import kotlinx.coroutines.flow.Flow

/** Videos de YouTube (función oculta): buscar por nombre y obtener las calidades de uno. */
interface VideoSource {
    /** La primera página de videos (no canciones de YouTube Music) para [query]. */
    suspend fun search(query: String): VideoPage

    /** La página siguiente de una búsqueda ([VideoPage.next] de la anterior). */
    suspend fun more(page: VideoPage): VideoPage

    /** Título, calidades, sonido y relacionados del video [id]; lanza una excepción si no se puede ver. */
    suspend fun details(id: String): VideoDetails

    /**
     * Título y descripción en [languageCode] (el idioma original): YouTube traduce los de muchos videos al idioma del
     * teléfono. null si no se pudo.
     */
    suspend fun text(id: String, languageCode: String): VideoText?
}

/** [SponsorBlock](https://sponsor.ajay.app): tramos para saltar; lista vacía si no hay o no se pudo preguntar. */
interface SkipSegments {
    suspend fun forVideo(id: String): List<SkipSegment>
}

/** Historial de videos y hasta dónde se vio cada uno ("Seguir viendo"). */
interface VideoHistory {
    /** Del más reciente al más viejo. */
    fun observe(): Flow<List<WatchedVideo>>

    /** Dónde se quedó; null si nunca se vio o se terminó. */
    suspend fun position(id: String): Long?

    suspend fun save(video: VideoResult, positionMs: Long)

    suspend fun remove(id: String)

    suspend fun clear()
}

/** Descargar videos al teléfono (Películas/Sonora), con su notificación de progreso. */
interface VideoDownloads {
    fun enqueue(request: VideoDownloadRequest)
}

/** Los videos que ya se bajaron, del más nuevo al más viejo. */
interface DownloadedVideos {
    fun observe(): Flow<List<DownloadedVideo>>

    /** Borra el archivo; false si el sistema no lo permite. */
    suspend fun delete(video: DownloadedVideo): Boolean
}
