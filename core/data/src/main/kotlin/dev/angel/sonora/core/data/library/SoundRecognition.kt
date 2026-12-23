package dev.angel.sonora.core.data.library

import dev.angel.sonora.core.data.mapper.toDomain
import dev.angel.sonora.core.database.dao.TrackDao
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.InvalidTagKeyException
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.AudioFingerprinter
import dev.angel.sonora.core.domain.repository.ArtworkSearch
import dev.angel.sonora.core.domain.repository.SongMatch
import dev.angel.sonora.core.domain.repository.SongQuery
import dev.angel.sonora.core.domain.streaming.TagLookup
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * Último recurso de "Buscar carátulas" cuando el nombre no sirve ("YO ESTOY JAPI", "Nota de voz 003", "track01"):
 * reconocer la canción por cómo suena. Saca la huella acústica de los primeros 2 minutos (Chromaprint, el motor
 * nativo), pregunta a AcoustID qué grabación es y, con ese título y artista, la busca en los catálogos como si el
 * archivo se llamara así. null si no hay clave de AcoustID, no se reconoce o el audio no se puede leer.
 */
fun interface SoundRecognition {
    suspend fun identify(sourceId: String, durationMs: Long): SongMatch?
}

class AcoustIdSoundRecognition @Inject constructor(
    private val trackDao: TrackDao,
    private val fingerprinter: AudioFingerprinter,
    private val lookup: TagLookup,
    private val search: ArtworkSearch,
) : SoundRecognition {

    override suspend fun identify(sourceId: String, durationMs: Long): SongMatch? {
        if (!lookup.available()) return null
        val track = trackDao.getBySource(TrackSource.LOCAL.key, sourceId)?.toDomain() ?: return null
        val fingerprint = try {
            fingerprinter.fingerprint(track)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Un archivo que no se puede decodificar no es una falla de red: simplemente no se reconoce.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.LIBRARY_RECOGNITION, e)
            return null
        }
        val heard = try {
            lookup.lookup(fingerprint).firstOrNull { it.score >= MIN_SCORE }
        } catch (
            @Suppress("SwallowedException") e: InvalidTagKeyException,
        ) {
            null
        } ?: return null
        // Con el nombre reconocido por el sonido, el nombre del archivo ya no cuenta: se le pone el original.
        return search.identify(SongQuery(heard.title, heard.artist, heard.album.orEmpty(), durationMs))?.copy(renameSuggested = true)
    }

    private companion object {
        /** AcoustID da 0–1; por debajo de esto suele ser otra canción parecida. */
        const val MIN_SCORE = 0.7f
    }
}
