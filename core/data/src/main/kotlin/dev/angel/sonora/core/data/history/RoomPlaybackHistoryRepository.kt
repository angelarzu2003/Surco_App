package dev.angel.sonora.core.data.history

import android.database.sqlite.SQLiteConstraintException
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.ImportedPlay
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.repository.PlaybackHistoryRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

@Singleton
class RoomPlaybackHistoryRepository @Inject constructor(
    private val signalDao: SignalDao,
    private val settings: SettingsRepository,
    @IoDispatcher private val io: CoroutineDispatcher,
) : PlaybackHistoryRepository {

    /**
     * Con el historial en pausa ("Tus datos") no se guarda nada. Si la canción ya no está en la base (se borró mientras
     * sonaba), la escucha se pierde: antes la clave foránea fallaba y cerraba la app con la música sonando.
     */
    override suspend fun record(event: PlayEvent) = withContext(io) {
        if (settings.settings.first().recommendations.historyPaused) return@withContext
        try {
            signalDao.insertPlayEvent(
                PlayEventEntity(
                    trackId = event.trackId.value,
                    startedAt = event.startedAtMs,
                    listenedMs = event.listenedMs,
                    fraction = event.fraction,
                    endReason = event.endReason.name,
                    origin = event.origin.name,
                    output = event.output.name,
                ),
            )
        } catch (e: SQLiteConstraintException) {
            // La canción ya no existe: nada que anotar.
            Faults.note(ErrorCode.DATA_HISTORY, e)
        }
    }

    /**
     * Las escuchas de otra app no dicen cuánto se oyó: cuentan como una escucha a medias ([IMPORTED_FRACTION], ni
     * completa ni saltada), para que sumen al gusto sin pesar más que lo escuchado en Surco. Sin duración se toma la de
     * una canción típica: la duración se recupera de lo escuchado y la fracción, y sin ella la escucha no contaría.
     */
    override suspend fun importPlays(plays: List<ImportedPlay>): Int = withContext(io) {
        if (plays.isEmpty() || settings.settings.first().recommendations.historyPaused) return@withContext 0
        val existing = plays.map { it.trackId.value }.distinct().chunked(MAX_QUERY_IDS)
            .flatMap { signalDao.playTimes(it) }
            .mapTo(HashSet()) { it.trackId to it.startedAt }
        val fresh = plays.distinctBy { it.trackId.value to it.startedAtMs }
            .filter { (it.trackId.value to it.startedAtMs) !in existing }
        fresh.map { play ->
            val duration = play.durationMs.takeIf { it > 0 } ?: TYPICAL_SONG_MS
            PlayEventEntity(
                trackId = play.trackId.value,
                startedAt = play.startedAtMs,
                listenedMs = (duration * IMPORTED_FRACTION).toLong(),
                fraction = IMPORTED_FRACTION,
                endReason = PlayEndReason.STOPPED.name,
                origin = IMPORTED_ORIGIN,
                output = AudioOutput.UNKNOWN.name,
            )
        }.chunked(INSERT_CHUNK).forEach { signalDao.insertPlayEvents(it) }
        fresh.size
    }

    internal companion object {
        const val IMPORTED_FRACTION = 0.6f

        /** Se lee como MANUAL (lo que no se reconoce); queda marcado por si un día hay que separarlas. */
        const val IMPORTED_ORIGIN = "IMPORTED"
        const val TYPICAL_SONG_MS = 210_000L
        const val MAX_QUERY_IDS = 500
        const val INSERT_CHUNK = 500
    }
}
