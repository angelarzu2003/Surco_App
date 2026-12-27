package dev.angel.sonora.core.data.quality

import androidx.test.core.app.ApplicationProvider
import dev.angel.sonora.core.data.DatabaseTest
import dev.angel.sonora.core.data.library.AudioDocument
import dev.angel.sonora.core.data.library.AudioTagReader
import dev.angel.sonora.core.data.library.AudioTags
import dev.angel.sonora.core.data.library.PhoneDeletion
import dev.angel.sonora.core.data.online.RoomDownloadStore
import dev.angel.sonora.core.data.online.RoomRemoteTrackRepository
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.Diagnostics
import dev.angel.sonora.core.domain.streaming.BetterVersions
import dev.angel.sonora.core.domain.streaming.QualityOption
import dev.angel.sonora.core.domain.streaming.QualityOptionsFinder
import dev.angel.sonora.core.testing.FakeDiagnostics
import dev.angel.sonora.core.testing.FakeDownloader
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakePlayQueue
import java.util.Collections
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** Lo común de las pruebas de "Mejorar calidad": una biblioteca real en memoria y un buscador que contesta lo que se le diga. */
abstract class QualityDatabaseTest : DatabaseTest() {

    @get:Rule
    val folder = TemporaryFolder()

    protected val finder = ScriptedFinder()
    protected val network = FakeNetworkStatus()
    protected val downloader = FakeDownloader()
    protected val dao by lazy { db.qualityDao() }
    protected val remotes by lazy { RoomRemoteTrackRepository(db, db.trackDao(), Dispatchers.IO) }
    protected val downloads by lazy { RoomDownloadStore(db.streamingDao(), Dispatchers.IO) }
    protected val files = ScriptedFiles()
    protected val formats by lazy { MissingFormats(dao, downloads, files) }
    protected val request by lazy { ReviewRequest(ApplicationProvider.getApplicationContext()) }
    protected val analysis by lazy { QualityAnalysis(dao, formats, request, { finder }, network, NO_PAUSES, Dispatchers.IO) }
    protected val swapper by lazy { VersionSwapper(dao, remotes, downloader) }
    protected val queue = FakePlayQueue()

    /** Los archivos del teléfono que se borraron, y lo que contesta Android al pedirle que borre uno. */
    protected val deleted: MutableList<String> = Collections.synchronizedList(mutableListOf())
    protected var phoneAnswer = PhoneDeletion.DONE

    /** Lo que quedó anotado de los que no se borraron. */
    protected val notes = MutableStateFlow<List<String>>(emptyList())
    private val diagnostics = object : Diagnostics by FakeDiagnostics() {
        override fun event(area: String, message: String) = notes.update { it + message }
    }
    protected val replaced by lazy { newReplaced() }

    /** Otro es como volver a abrir la app. */
    protected fun newReplaced() = ReplacedFiles(
        dao,
        db.trackDao(),
        downloads,
        downloader,
        queue,
        { track -> phoneAnswer.also { if (it == PhoneDeletion.DONE) deleted += track.uri } },
        files,
        diagnostics,
    )

    /** Un MP3 del teléfono; con 320 es Alta, con 192 Estándar y con 128 Baja. */
    protected fun mp3(id: String, kbps: Int?, title: String = "Canción $id"): TrackEntity =
        entity(id, title = title).copy(mimeType = "audio/mpeg", bitrateKbps = kbps, bitDepth = null)

    /** La canción [title] en [source], en Opus de [kbps]. */
    protected fun opus(title: String, kbps: Int = 160, source: TrackSource = TrackSource.YOUTUBE) = QualityOption(
        remote = RemoteTrack(source, "id-de-$title", title, "Artista", durationMs = 200_000),
        title = title,
        artist = "Artista",
        candidate = StreamCandidate(ProviderId.NEWPIPE, "https://a.example/$title", "audio/webm", kbps, 48_000),
        sizeBytes = 4_000_000,
        sizeEstimated = false,
    )

    protected fun flac(title: String) = opus(title, source = TrackSource.JAMENDO).let {
        it.copy(candidate = StreamCandidate(ProviderId.JAMENDO, "https://b.example/$title", "audio/flac", bitDepth = 16))
    }

    /** Como al terminar una descarga: [kbps] es lo que de verdad trae el archivo. */
    protected suspend fun finishDownload(
        id: TrackId,
        kbps: Int = 150,
        mimeType: String = "audio/webm",
        path: String = "/data/x/$id.webm",
    ) {
        downloads.markQueued(listOf(id))
        downloads.markDone(id, DownloadedFile(path, mimeType, 4_000_000, kbps, 48_000, null))
    }

    /** Lo mismo con su archivo de verdad en el teléfono, que dura [lastsMs]. */
    protected suspend fun arrives(id: TrackId, kbps: Int = 150, mimeType: String = "audio/webm", lastsMs: Long = 200_000) {
        val file = folder.newFile(nameOf(id)).apply { writeText("audio") }
        lasts(id, lastsMs)
        finishDownload(id, kbps, mimeType, file.path)
    }

    protected fun lasts(id: TrackId, ms: Long) {
        files.contents[nameOf(id)] = AudioTags(durationMs = ms)
    }

    private fun nameOf(id: TrackId) = "${id.value}.webm"

    protected class ScriptedFiles : AudioTagReader {
        /** Por nombre de archivo: lo que dice de sí mismo. */
        val contents = mutableMapOf<String, AudioTags>()
        val read = mutableListOf<String>()

        override fun read(document: AudioDocument): AudioTags {
            read += document.name
            return contents[document.name] ?: AudioTags()
        }
    }

    protected class ScriptedFinder : QualityOptionsFinder {
        /** Por título: qué contesta. Sin nada escrito, que no hay ninguna mejor; null, que no contestó. */
        val answers = mutableMapOf<String, List<QualityOption>?>()

        /** Los títulos cuya respuesta se quedó a medias: puede haber algo mejor que lo que dice [answers]. */
        val halfway = mutableSetOf<String>()

        /** Las canciones por las que se preguntó, en orden, con la calidad que había que mejorar. */
        val asked: MutableList<Pair<String, QualityLevel>> = Collections.synchronizedList(mutableListOf())

        /** Lo que pasa mientras se busca cada una. */
        var onAsk: (title: String) -> Unit = {}

        override suspend fun find(title: String, artist: String, durationMs: Long): List<QualityOption> = emptyList()
        override suspend fun findFlac(title: String, artist: String, durationMs: Long): List<QualityOption> = emptyList()

        override suspend fun findBetter(track: Track, than: QualityLevel): BetterVersions {
            asked += track.title to than
            onAsk(track.title)
            val found = if (track.title in answers) answers[track.title] else emptyList()
            return BetterVersions(found.orEmpty(), complete = found != null && track.title !in halfway)
        }
    }

    private companion object {
        val NO_PAUSES = StreamingConfig(
            qualityLookupInterval = Duration.ZERO,
            losslessLookupInterval = Duration.ZERO,
            qualityReconnectWait = 300.milliseconds,
        )
    }
}
