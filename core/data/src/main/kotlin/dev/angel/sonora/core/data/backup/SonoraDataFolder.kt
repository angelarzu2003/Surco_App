package dev.angel.sonora.core.data.backup

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.data.quality.MissingFormats
import dev.angel.sonora.core.database.cipher.LostLibrary
import dev.angel.sonora.core.database.dao.SignalDao
import dev.angel.sonora.core.database.entity.PlayEventEntity
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.DownloadNames
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.DownloadedFile
import dev.angel.sonora.core.domain.model.PerformanceMode
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.recommendation.TasteStore
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.domain.repository.PlaylistRepository
import dev.angel.sonora.core.domain.repository.ProblemLog
import dev.angel.sonora.core.domain.repository.SavedUserData
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.repository.UserDataFolder
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * La carpeta `Surco/` (o `Surco Exp/` en la versión experimental) en la raíz del almacenamiento: `datos/` con
 * Me gusta, listas, historial y ajustes, y las canciones descargadas, sueltas. Sobrevive a desinstalar la app; al
 * instalar desde cero se ofrece usar lo guardado (ADR 0029). Sin permiso no hace nada.
 */
@Singleton
class SonoraDataFolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: FileLibraryBackup,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val settings: SettingsRepository,
    private val signals: SignalDao,
    private val downloads: DownloadStore,
    private val taste: TasteStore,
    private val problems: ProblemLog,
    private val formats: MissingFormats,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : UserDataFolder {

    private val writing = Mutex()
    private var autoSave: Job? = null

    /** Hubo un cambio de Me gusta, listas, ajustes o gustos desde el último guardado (al arrancar no se sabe: sí). */
    @Volatile private var dirty = true

    /** Escuchas que había en el último guardado bueno; -1 = todavía ninguno en este proceso. */
    @Volatile private var playsAtLastSave = -1

    @Volatile private var chosenRoot: File? = null

    private val root: File
        get() = chosenRoot ?: chooseRoot().also { if (hasAccess) chosenRoot = it }
    private val dataDir: File get() = File(root, DATA_DIR)
    private val dataFile: File get() = File(dataDir, DATA_FILE)

    override val hasAccess: Boolean get() = accessCheck()

    override val rootDir: File? get() = if (hasAccess) root else null

    // La ya elegida (puede ser la vieja "Sonora" si guarda descargas); si no, la que se va a usar. Sin tocar el disco.
    override val folderName: String
        get() = chosenRoot?.name ?: if (isExperimental) EXPERIMENTAL_FOLDER else FOLDER

    private val isExperimental: Boolean get() = context.packageName.endsWith(EXPERIMENTAL_SUFFIX)

    /** Las pruebas lo reemplazan: el permiso de "todos los archivos" no se puede dar en Robolectric. */
    internal var accessCheck: () -> Boolean = ::systemAccess

    /** Le dice al teléfono qué archivos cambiaron: hasta entonces la galería sigue enseñando los de antes. */
    internal var tellPhone: (List<String>) -> Unit = { MediaScannerConnection.scanFile(context, it.toTypedArray(), null, null) }

    private fun systemAccess(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    override suspend fun saved(): SavedUserData? = withContext(io) {
        if (!hasAccess || !dataFile.isFile) return@withContext null
        val data = read() ?: return@withContext null
        SavedUserData(likes = data.likes.size, playlists = data.playlists.size, plays = data.history.size, savedAtMs = data.savedAt)
    }

    /**
     * Siempre escribe ("Guardar ahora" en Ajustes lo usa directo). El conteo de escuchas se toma antes de armar la foto
     * y se recuerda solo si se escribió bien; [dirty] se baja antes: un cambio que llegue a mitad del guardado lo vuelve a
     * subir y entra en el siguiente, no se pierde.
     */
    override suspend fun save() {
        if (!hasAccess) return
        withContext(io) {
            writing.withLock {
                val plays = signals.playEventCount()
                dirty = false
                var saved = false
                try {
                    val text = JSON.encodeToString(UserDataFile.serializer(), snapshot())
                    dataDir.mkdirs()
                    keepPrevious()
                    writeSafely(dataFile, text)
                    saved = true
                } finally {
                    // Falle lo que falle (el disco o la base), el cambio sigue pendiente para el próximo guardado.
                    if (!saved) dirty = true
                }
                playsAtLastSave = plays
            }
        }
    }

    /**
     * Lo que usan el guardado periódico, el de cambios y el de "al salir": sin escuchas nuevas ni cambios no se vuelve a
     * leer el historial ni a reescribir el archivo (antes se hacía cada 15 minutos aunque nada hubiera cambiado). Se
     * compara "distinto" y no "mayor": borrar el historial baja el conteo y también hay que guardarlo. Con el historial
     * fuera de la carpeta las escuchas no cuentan (volver a encenderlo es un cambio de ajustes: sí guarda).
     */
    internal suspend fun saveIfChanged(): Boolean {
        val playsChanged = settings.settings.first().historyInDataFolder && signals.playEventCount() != playsAtLastSave
        if (!dirty && !playsChanged) return false
        save()
        return true
    }

    /**
     * Lo de la biblioteca de [FileLibraryBackup] más el historial (con las canciones una sola vez) y los ajustes. Con
     * "Guardar el historial" apagado van vacíos el historial y sus canciones: el formato (v2) no cambia y la restauración
     * ya no hace nada con un historial vacío.
     */
    private suspend fun snapshot(): UserDataFile {
        val library = backup.snapshot()
        val current = settings.settings.first()
        val recent = if (current.historyInDataFolder) signals.recentPlayEvents(MAX_HISTORY) else emptyList()
        // Por id y no por la biblioteca: lo escuchado en línea sin guardarlo también cuenta.
        val byId = this.library.getTracks(recent.map { TrackId(it.trackId) }.distinct()).associateBy { it.id.value }
        val events = recent.filter { it.trackId in byId }
        val tracks = events.map { it.trackId }.distinct()
        val index = tracks.withIndex().associate { (i, id) -> id to i }
        return UserDataFile(
            savedAt = System.currentTimeMillis(),
            likes = library.likes,
            playlists = library.playlists,
            tracks = tracks.mapNotNull { byId[it]?.toBackup() },
            history = events.map {
                HistoryEntry(index.getValue(it.trackId), it.startedAt, it.listenedMs, it.fraction, it.endReason, it.origin)
            },
            settings = SavedSettings.from(current),
            tastes = taste.seeds().map { SavedTaste(it.kind.name, it.value) },
        )
    }

    @OptIn(FlowPreview::class)
    override fun startAutoSave() {
        if (autoSave?.isActive == true) return
        autoSave = scope.launch {
            // Tras cada cambio de Me gusta, listas o ajustes (los seguidos se juntan) y cada rato por el historial.
            launch {
                combine(
                    library.observeTracks(TrackFilter.Liked),
                    playlists.observePlaylists(),
                    settings.settings,
                    taste.observeSeeds(),
                ) { _, _, _, _ -> }
                    .drop(1)
                    .onEach { dirty = true }
                    .debounce(CHANGE_DELAY_MS)
                    // Si la base no se puede leer (dañada, sin espacio) se sigue intentando, y queda el guardado periódico.
                    .keepTrying(ErrorCode.DATA_WATCH)
                    .collect { saveQuietly() }
            }
            while (true) {
                delay(PERIODIC_MS)
                saveQuietly()
            }
        }
    }

    override fun saveSoon() {
        scope.launch { saveQuietly() }
    }

    /**
     * Hasta que se responde "Usar datos de usuario guardados" (o la app ya tenía datos) no se escribe nada: una
     * instalación nueva y vacía pisaría lo guardado.
     */
    internal suspend fun saveQuietly() {
        try {
            // Si la biblioteca se perdió, tampoco: la copia de la carpeta es lo único que queda de ella.
            if (!settings.settings.first().restoreOffered || libraryLost()) return
            saveIfChanged()
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin espacio, la carpeta borrada a mano o la base sin responder: se intenta en el próximo cambio. Cualquier
            // otro error también: uno sin atrapar apagaba el guardado automático hasta volver a abrir la app.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            problems.record(ErrorCode.DATA_SAVE, e)
        }
    }

    private val lost = LostLibrary(context)

    override suspend fun libraryLost(): Boolean = withContext(io) {
        // La base se abre con la primera consulta, y es ahí donde se descubre que está dañada. Sin espacio o sin Keystore no
        // abre y no se sabe: vale lo que diga la marca y se vuelve a mirar en la próxima.
        nullOnFault(ErrorCode.DATA_WATCH) { signals.playEventCount() }
        lost.isLost
    }

    override fun forgetLoss() = lost.forget()

    private val restoringMark = File(context.filesDir, "recuperando")

    override var restoring: Boolean
        get() = restoringMark.exists()
        set(value) {
            if (value) restoringMark.createNewFile() else restoringMark.delete()
        }

    override suspend fun restore(): BackupSummary = withContext(io) {
        val data = read() ?: throw IOException("No hay datos de Surco en la carpeta")
        val summary = backup.restore(BackupFile(likes = data.likes, playlists = data.playlists))
        restoreHistory(data)
        data.settings?.applyTo(settings)
        restoreTastes(data)
        relinkDownloads(data)
        // Abrir cada archivo tarda: que no lo espere quien está recuperando sus datos.
        scope.launch(io) { nullOnFault(ErrorCode.LIBRARY_TAGS) { formats.read() } }
        summary
    }

    /** Lo elegido en "Dinos qué te gusta": así no se vuelve a preguntar tras reinstalar. No pisa gustos ya elegidos. */
    private suspend fun restoreTastes(data: UserDataFile) {
        val saved = data.tastes.mapNotNull { taste ->
            enumValues<TasteSeed.Kind>().firstOrNull { it.name == taste.kind }?.let { TasteSeed(it, taste.value) }
        }
        if (saved.isEmpty() || taste.seeds().isNotEmpty()) return
        taste.setSeeds(saved)
        settings.updateRecommendations { it.copy(onboardingDone = true) }
    }

    /** El historial solo se recupera en una app sin escuchas (si no, se duplicaría). */
    private suspend fun restoreHistory(data: UserDataFile) {
        if (data.history.isEmpty() || signals.playEventCount() > 0) return
        val tracks = backup.resolve(data.tracks)
        val events = data.history.mapNotNull { entry ->
            val track = tracks.getOrNull(entry.track) ?: return@mapNotNull null
            PlayEventEntity(
                trackId = track.id.value,
                startedAt = entry.at,
                listenedMs = entry.listenedMs,
                fraction = entry.fraction,
                endReason = entry.end,
                origin = entry.origin,
                output = RESTORED_OUTPUT,
            )
        }
        // Todo de una vez (Room lo hace en una transacción): si se cortaba a la mitad ya había escuchas y el resto no volvía.
        signals.insertPlayEvents(events)
    }

    /** Las canciones en línea que ya estaban descargadas en la carpeta vuelven a contar como descargadas. */
    private suspend fun relinkDownloads(data: UserDataFile) {
        val files = downloadDirs().flatMap {
            it.listFiles().orEmpty().toList()
        }.filter { it.isFile }.associateBy { it.nameWithoutExtension }
        if (files.isEmpty()) return
        val remote = (data.likes + data.playlists.flatMap { it.tracks } + data.tracks)
            .filter { files.containsKey(DownloadNames.baseName(TrackSource.fromKey(it.source), it.id)) }
            .distinctBy { it.source to it.id }
        backup.resolve(remote).filterNotNull().filter { it.isRemote }.forEach { track ->
            val (source, id) = RemoteTrack.parseUri(track.uri) ?: return@forEach
            val file = files[DownloadNames.baseName(source, id)] ?: return@forEach
            if (downloads.get(track.id) != null) return@forEach
            // El registro solo actualiza descargas que ya existen: primero se anota y luego se da por terminada.
            downloads.markQueued(listOf(track.id))
            downloads.markDone(
                track.id,
                DownloadedFile(
                    path = file.absolutePath,
                    mimeType = DownloadNames.mimeFor(file.extension),
                    sizeBytes = file.length(),
                    bitrateKbps = QualityClassifier.estimateBitrateKbps(file.length(), track.durationMs),
                    sampleRateHz = null,
                    bitDepth = null,
                ),
            )
        }
    }

    override suspend fun clearPrevious() {
        withContext(io) {
            writing.withLock {
                File(dataDir, PREVIOUS_DIR).listFiles().orEmpty()
                    .filter { it.name.startsWith(PREVIOUS_PREFIX) || it.name.startsWith(OLD_PREVIOUS_PREFIX) }
                    .forEach { it.delete() }
            }
        }
    }

    override suspend fun setAside() {
        withContext(io) {
            if (!dataDir.isDirectory) return@withContext
            val target = File(root, "$DATA_DIR-apartados-${stamp()}")
            if (!dataDir.renameTo(target)) throw IOException("No se pudo apartar la carpeta de datos")
        }
    }

    override suspend fun downloadsDirectory(): File? {
        if (!hasAccess || !settings.settings.first().downloadsShared) return null
        return root.takeIf { it.isDirectory || it.mkdirs() }
    }

    override fun isInDownloads(file: File): Boolean = DownloadNames.isDownload(file.name) &&
        downloadDirs().any { it.canonicalFile == file.canonicalFile.parentFile }

    private fun downloadDirs(): List<File> = OLD_DOWNLOAD_DIRS.map { File(root, it) } + root

    /**
     * Las subcarpetas de versiones anteriores quedan vacías: todo pasa directo a la carpeta, y con el nombre de hoy
     * ([DownloadNames.saved]). Primero se mueve y después se corrige el registro buscando por nombre, así que si la app se
     * cierra a la mitad, el siguiente arranque lo termina.
     */
    override suspend fun gatherDownloads() {
        if (!hasAccess) return
        withContext(io) {
            OLD_DOWNLOAD_DIRS.map { File(root, it) }.forEach { dir ->
                dir.listFiles().orEmpty().filter { it.isFile && DownloadNames.isDownload(it.name) }.forEach { file ->
                    val target = File(root, file.name)
                    if (!target.exists()) file.renameTo(target)
                }
                // Solo si quedó vacía: delete() no borra una carpeta con algo dentro.
                dir.delete()
            }
            renameOldDownloads(root).takeIf { it.isNotEmpty() }?.let(tellPhone)
            downloads.observeAll().first().filter { it.state == DownloadState.DONE }.forEach { download ->
                val file = downloads.file(download.track.id) ?: return@forEach
                val moved = File(root, DownloadNames.saved(File(file.path).name))
                if (!File(file.path).exists() && moved.isFile) {
                    downloads.markDone(download.track.id, file.copy(path = moved.absolutePath))
                }
            }
        }
    }

    private fun read(): UserDataFile? = try {
        dataFile.takeIf {
            it.isFile && it.length() <= MAX_FILE_BYTES
        }?.readText()?.let { JSON.decodeFromString(UserDataFile.serializer(), it) }
    } catch (
        // Una copia dañada (p. ej. editada a mano) no rompe nada: se trata como si no hubiera datos.
        e: SerializationException,
    ) {
        problems.record(ErrorCode.DATA_READ, e)
        null
    } catch (e: IOException) {
        problems.record(ErrorCode.DATA_READ, e)
        null
    }

    /** Una vez al día la copia actual pasa a `anteriores/`; se conservan las 3 más nuevas. */
    private fun keepPrevious() {
        if (!dataFile.isFile) return
        val previous = File(dataDir, PREVIOUS_DIR).apply { mkdirs() }
        val copies = previous.listFiles().orEmpty()
            .filter { it.name.startsWith(PREVIOUS_PREFIX) || it.name.startsWith(OLD_PREVIOUS_PREFIX) }
            .sortedByDescending { it.name }
        val newest = copies.firstOrNull()?.lastModified() ?: 0L
        if (System.currentTimeMillis() - newest < DAY_MS) return
        dataFile.copyTo(File(previous, "$PREVIOUS_PREFIX${stamp()}.json"), overwrite = true)
        copies.drop(KEEP_PREVIOUS - 1).forEach { it.delete() }
    }

    /** Se escribe aparte y se renombra: si el teléfono se apaga a la mitad, queda la copia completa anterior. */
    private fun writeSafely(target: File, text: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        FileOutputStream(temp).use { output ->
            output.write(text.toByteArray())
            output.fd.sync()
        }
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) throw IOException("No se pudo guardar ${target.name}")
        }
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())

    @Suppress("DEPRECATION") // Con "Acceso a todos los archivos" esta es la raíz real del almacenamiento compartido.
    private fun storageRoot(): File = Environment.getExternalStorageDirectory()

    /**
     * Hasta la 1.9 la carpeta se llamaba `Sonora/`. Si quedó y todavía no hay `Surco/`, se renombra, salvo que tenga
     * canciones en `Descargas/`: la base guarda la ruta completa de cada descarga y Android las tiene indexadas ahí,
     * así que en ese caso se sigue usando la carpeta vieja tal cual (nada se rompe ni se pierde).
     */
    private fun chooseRoot(): File {
        val current = File(storageRoot(), if (isExperimental) EXPERIMENTAL_FOLDER else FOLDER)
        val old = File(storageRoot(), if (isExperimental) "Sonora Exp" else "Sonora")
        if (current.exists() || !old.isDirectory || !hasAccess) return current.also(::renameOldDataFile)
        val hasDownloads = (OLD_DOWNLOAD_DIRS.map { File(old, it) } + old).any { dir -> dir.listFiles().orEmpty().any { it.isFile } }
        val chosen = if (hasDownloads || !old.renameTo(current)) old else current
        return chosen.also(::renameOldDataFile)
    }

    /** `sonora-datos.json` → `surco-datos.json` dentro de la misma carpeta (si no existe ya el nuevo). */
    private fun renameOldDataFile(folder: File) {
        val old = File(folder, "$DATA_DIR/$OLD_DATA_FILE")
        val current = File(folder, "$DATA_DIR/$DATA_FILE")
        if (old.isFile && !current.exists()) old.renameTo(current)
    }

    internal companion object {
        const val DATA_DIR = "datos"
        const val DATA_FILE = "surco-datos.json"
        const val OLD_DATA_FILE = "sonora-datos.json"
        private val OLD_DOWNLOAD_DIRS = listOf("Descargas", "downloads")
        private const val PREVIOUS_DIR = "anteriores"
        private const val PREVIOUS_PREFIX = "surco-datos-"

        // Las copias de antes de la 2.0: "surco-" va después de "sonora-" al ordenar, así que se borran primero.
        private const val OLD_PREVIOUS_PREFIX = "sonora-datos-"
        private const val EXPERIMENTAL_SUFFIX = ".experimental"
        private const val FOLDER = "Surco"
        private const val EXPERIMENTAL_FOLDER = "Surco Exp"
        private const val RESTORED_OUTPUT = "restored"
        private const val MAX_HISTORY = 5_000

        private const val KEEP_PREVIOUS = 3
        private const val CHANGE_DELAY_MS = 5_000L
        private const val PERIODIC_MS = 15 * 60 * 1000L
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val MAX_FILE_BYTES = 20L * 1024 * 1024
        val JSON = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

/** Pone a las descargas de [folder] el nombre de hoy. Devuelve las rutas que cambiaron, la de antes y la nueva de cada una. */
private fun renameOldDownloads(folder: File): List<String> = folder.listFiles().orEmpty()
    .filter { it.isFile && DownloadNames.saved(it.name) != it.name }
    .map { it to File(folder, DownloadNames.saved(it.name)) }
    .filter { (old, renamed) -> !renamed.exists() && old.renameTo(renamed) }
    .flatMap { (old, renamed) -> listOf(old.path, renamed.path) }

/**
 * `surco-datos.json`. Lleva "likes" y "playlists" como el respaldo de siempre: "Recuperar respaldo" también lo lee.
 * El historial apunta a [tracks] por posición para no repetir cada canción en cada escucha.
 */
@Serializable
internal data class UserDataFile(
    val app: String = "Surco",
    val version: Int = 2,
    val savedAt: Long = 0,
    val likes: List<BackupTrack> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val tracks: List<BackupTrack> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val settings: SavedSettings? = null,
    /** "Dinos qué te gusta": artistas y géneros elegidos. */
    val tastes: List<SavedTaste> = emptyList(),
)

@Serializable
internal data class SavedTaste(val kind: String, val value: String)

@Serializable
internal data class HistoryEntry(
    val track: Int,
    val at: Long,
    val listenedMs: Long,
    val fraction: Float,
    val end: String,
    val origin: String,
)

/** Solo ajustes de gusto: nunca claves, tokens ni servidores propios. */
@Serializable
internal data class SavedSettings(
    val themeMode: String? = null,
    val performanceMode: String? = null,
    val dynamicColor: Boolean? = null,
    val pastelPalette: String? = null,
    val customColor: Int? = null,
    val crossfadeSeconds: Int? = null,
    val automix: Boolean? = null,
    val skipSilence: Boolean? = null,
    val visualizer: Boolean? = null,
    val reorderLocked: Boolean? = null,
    val hiddenVideos: Boolean? = null,
    val skipSponsors: Boolean? = null,
    val videoBackgroundAudio: Boolean? = null,
    val downloadsInFolder: Boolean? = null,
    val historyInDataFolder: Boolean? = null,
) {
    suspend fun applyTo(settings: SettingsRepository) {
        applyLook(settings)
        crossfadeSeconds?.let { settings.setCrossfadeSeconds(it) }
        automix?.let { settings.setAutomix(it) }
        skipSilence?.let { settings.setSkipSilence(it) }
        visualizer?.let { settings.setVisualizer(it) }
        reorderLocked?.let { settings.setReorderLocked(it) }
        hiddenVideos?.let { settings.setHiddenVideos(it) }
        skipSponsors?.let { settings.setSkipSponsors(it) }
        videoBackgroundAudio?.let { settings.setVideoBackgroundAudio(it) }
        downloadsInFolder?.let { settings.setDownloadsInSonoraFolder(it) }
        historyInDataFolder?.let { settings.setHistoryInDataFolder(it) }
    }

    /** Tema, Modo Eco y colores. */
    private suspend fun applyLook(settings: SettingsRepository) {
        themeMode?.let { name -> enumValues<ThemeMode>().firstOrNull { it.name == name } }
            ?.let { settings.setThemeMode(it) }
        performanceMode?.let { name -> enumValues<PerformanceMode>().firstOrNull { it.name == name } }
            ?.let { settings.setPerformanceMode(it) }
        dynamicColor?.let { settings.setDynamicColor(it) }
        pastelPalette?.let { settings.setPastelPalette(it, customColor) }
    }

    companion object {
        fun from(settings: AppSettings) = SavedSettings(
            themeMode = settings.themeMode.name,
            performanceMode = settings.performanceMode.name,
            dynamicColor = settings.dynamicColor,
            pastelPalette = settings.pastelPalette,
            customColor = settings.customColor,
            crossfadeSeconds = settings.crossfadeSeconds,
            automix = settings.automix,
            skipSilence = settings.skipSilence,
            visualizer = settings.visualizer,
            reorderLocked = settings.reorderLocked,
            hiddenVideos = settings.hiddenVideos,
            skipSponsors = settings.skipSponsors,
            videoBackgroundAudio = settings.videoBackgroundAudio,
            downloadsInFolder = settings.downloadsInSonoraFolder,
            historyInDataFolder = settings.historyInDataFolder,
        )
    }
}
