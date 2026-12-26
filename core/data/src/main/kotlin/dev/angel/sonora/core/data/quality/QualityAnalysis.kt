package dev.angel.sonora.core.data.quality

import dagger.Lazy
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.QualityDao
import dev.angel.sonora.core.database.entity.QualityCheckEntity
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.streaming.BetterVersions
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.canImprove
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Por dónde va: [done] de [total] ya se buscaron y ahora le toca a [current]. */
data class QualityProgress(val done: Int, val total: Int, val current: Track)

/**
 * El recorrido de "Mejorar calidad": de una en una y con pausas, empezando por las que peor suenan. Cada respuesta se guarda
 * enseguida, así que se puede cortar en cualquier momento (salir de la app, quedarse sin Wi-Fi, pausar) y seguir donde iba.
 */
@Singleton
class QualityAnalysis @Inject constructor(
    private val dao: QualityDao,
    private val formats: MissingFormats,
    /** Trae consigo todas las fuentes en línea: se crea hasta que se busca, no al abrir la app. */
    private val finder: Lazy<QualityOptionsFinder>,
    private val network: NetworkStatus,
    private val config: StreamingConfig,
    @IoDispatcher private val io: CoroutineDispatcher,
) {
    private val oneAtATime = Mutex()
    private val _current = MutableStateFlow<Track?>(null)

    /** La que se está buscando; null si no está trabajando. */
    val current: StateFlow<Track?> = _current.asStateFlow()

    /** true si ya no queda ninguna por buscar; false si las páginas dejaron de contestar y hay que seguir más tarde. */
    suspend fun run(onProgress: suspend (QualityProgress) -> Unit = {}): Boolean = withContext(io) {
        oneAtATime.withLock {
            try {
                formats.read()
                reviewPending(onProgress)
            } finally {
                _current.value = null
            }
        }
    }

    /** Para que la cuenta de cada calidad salga completa desde que se abre la pantalla. */
    suspend fun readMissingFormats() = withContext(io) { formats.read() }

    /** Cuántas canciones tienen una versión mejor. */
    suspend fun improvable(): Int = withContext(io) { songs().count { it.options.isNotEmpty() } }

    private suspend fun songs() = dao.songs().map { it.toSong() }.withoutLeftovers()

    private suspend fun reviewPending(onProgress: suspend (QualityProgress) -> Unit): Boolean {
        val all = songs().filter { it.level.canImprove }
        val queue = ArrayDeque(all.filter { !it.reviewed }.sortedWith(NEXT_FIRST))
        var unanswered = 0
        while (queue.isNotEmpty()) {
            if (!network.canStream.value) return false
            val song = queue.removeFirst()
            _current.value = song.track
            onProgress(QualityProgress(all.size - queue.size - 1, all.size, song.track))
            val after = review(song)
            if (!after.reviewed) queue.addLast(after)
            unanswered = if (after.silences == 0) 0 else unanswered + 1
            // Las que ya habían fallado dicen menos de las páginas: puede ser que solo ellas no se dejen abrir.
            if (unanswered >= (if (song.silences == 0) MAX_UNANSWERED else MAX_REPEATED)) return false
            if (queue.isNotEmpty()) delay(pauseAfter(song))
        }
        return true
    }

    /** Las que ya están en Alta solo se buscan sin pérdida, y eso se pregunta a páginas que no se cansan tan pronto. */
    private fun pauseAfter(song: QualitySong): Duration =
        if (song.level == QualityLevel.HIGH) config.losslessLookupInterval else config.qualityLookupInterval

    /** Lo que se encuentra a medias ya se puede elegir, y más tarde se vuelve a preguntar por si hay algo mejor. */
    private suspend fun review(song: QualitySong): QualitySong {
        val found = nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) { finder.get().findBetter(song.track, song.level) }
            ?: BetterVersions(complete = false)
        val check = QualityCheckEntity(
            trackId = song.track.id.value,
            level = song.level.name,
            checkedAt = System.currentTimeMillis(),
            versions = SavedVersions.encode(found.options) ?: song.check?.versions?.takeIf { !found.complete },
            silent = if (found.complete) 0 else song.silences + 1,
        )
        dao.save(check)
        return QualitySong(song.track, song.level, check)
    }

    private val QualitySong.silences: Int get() = check?.silent ?: 0

    private companion object {
        /** Seguidas sin respuesta: no es la canción, son las páginas o la red. */
        const val MAX_UNANSWERED = 3
        const val MAX_REPEATED = 8

        /** Las que ya fallaron, al final; de las demás, primero las que más ganan (Baja, Estándar, Alta). */
        val NEXT_FIRST = compareBy<QualitySong> { it.check?.silent ?: 0 }.thenByDescending { it.level.ordinal }
    }
}
