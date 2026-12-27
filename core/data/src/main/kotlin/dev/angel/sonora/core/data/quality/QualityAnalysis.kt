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
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.streaming.BetterVersions
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.domain.streaming.canImprove
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Por dónde va: [done] de [total] ya se buscaron y ahora le toca a [current]. */
data class QualityProgress(val done: Int, val total: Int, val current: Track)

/** Un turno cada [interval], contado desde que empezó el anterior: lo que tarde en contestar ya es parte de la espera. */
internal class Pace(private val interval: Duration, private val time: TimeSource = TimeSource.Monotonic) {
    private var last: TimeMark? = null

    suspend fun next() {
        last?.let { delay(interval - it.elapsedNow()) }
        last = time.markNow()
    }
}

/**
 * El recorrido de "Mejorar calidad": con pausas y empezando por las que peor suenan. Cada respuesta se guarda enseguida, así
 * que se puede cortar en cualquier momento (salir de la app, quedarse sin Wi-Fi, pausar) y seguir donde iba.
 */
@Singleton
class QualityAnalysis @Inject constructor(
    private val dao: QualityDao,
    private val formats: MissingFormats,
    private val request: ReviewRequest,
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
                reviewAll(onProgress).also { if (it) request.finish() }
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

    /**
     * Mientras busca siguen llegando canciones (una lista que se está bajando) o cambian de calidad: al terminar se vuelve a
     * mirar. Antes se quedaban fuera, y con ellas pendientes la pantalla decía "En pausa" sin que nadie la pausara.
     */
    private suspend fun reviewAll(onProgress: suspend (QualityProgress) -> Unit): Boolean {
        val asked = HashSet<Pair<TrackId, QualityLevel>>()
        while (true) {
            val all = songs().filter { it.level.canImprove }
            val pending = all.filter { !it.reviewed && asked.add(it.track.id to it.level) }.sortedWith(NEXT_FIRST)
            if (pending.isEmpty()) return true
            if (!reviewSongs(pending, all.size, onProgress)) return false
        }
    }

    /**
     * Las que ya están en Alta solo se buscan sin pérdida, en páginas que no se cansan tan pronto: van por su lado, a su
     * paso, en vez de esperar turno detrás de las que sí se preguntan en YouTube.
     */
    private suspend fun reviewSongs(pending: List<QualitySong>, total: Int, onProgress: suspend (QualityProgress) -> Unit): Boolean =
        coroutineScope {
            val answered = AtomicInteger(total - pending.size)
            val (high, lower) = pending.partition { it.level == QualityLevel.HIGH }
            val lines = listOf(lower to config.qualityLookupInterval, high to config.losslessLookupInterval).map { (songs, interval) ->
                async {
                    reviewInOrder(songs, Pace(interval), answered) {
                        _current.value = it
                        onProgress(QualityProgress(answered.get(), total, it))
                    }
                }
            }
            lines.awaitAll().all { it }
        }

    private suspend fun reviewInOrder(
        songs: List<QualitySong>,
        pace: Pace,
        answered: AtomicInteger,
        onSong: suspend (Track) -> Unit,
    ): Boolean {
        val queue = ArrayDeque(songs)
        var unanswered = 0
        while (queue.isNotEmpty()) {
            pace.next()
            if (!online()) return false
            val song = queue.removeFirst()
            onSong(song.track)
            val after = review(song)
            if (after.reviewed) answered.incrementAndGet() else queue.addLast(after)
            unanswered = if (after.silences == 0) 0 else unanswered + 1
            // Las que ya habían fallado dicen menos de las páginas: puede ser que solo ellas no se dejen abrir.
            if (unanswered >= (if (song.silences == 0) MAX_UNANSWERED else MAX_REPEATED)) return false
        }
        return true
    }

    /**
     * Un corte breve de la red bastaba para dejarlo y descansar 10 minutos, luego 20, luego 30: se le da un momento para
     * volver.
     */
    private suspend fun online(): Boolean = withTimeoutOrNull(config.qualityReconnectWait) { network.canStream.first { it } } == true

    /** Lo que se encuentra a medias ya se puede elegir, y más tarde se vuelve a preguntar por si hay algo mejor. */
    private suspend fun review(song: QualitySong): QualitySong {
        val found = nullOnFault(ErrorCode.LIBRARY_BETTER_VERSION) { finder.get().findBetter(song.track, song.level) }
            ?: BetterVersions(complete = false)
        // Se fue la red a la mitad: no es que las páginas no contesten, y no gasta uno de sus intentos.
        if (!found.complete && found.options.isEmpty() && !network.canStream.value) return song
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
