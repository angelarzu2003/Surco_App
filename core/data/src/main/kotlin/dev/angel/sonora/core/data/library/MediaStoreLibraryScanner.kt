package dev.angel.sonora.core.data.library

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.data.di.ApplicationScope
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.dao.StreamingDao
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.AppError
import dev.angel.sonora.core.domain.model.DownloadNames
import dev.angel.sonora.core.domain.model.FolderSummary
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.ScanProgress
import dev.angel.sonora.core.domain.model.ScanState
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.LibraryScanner
import dev.angel.sonora.core.domain.repository.SettingsRepository
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Arma la biblioteca del teléfono y la guarda en Room. Lo normal son las carpetas que el usuario eligió, sin ningún permiso
 * global ([FolderLibraryReader]); si además dio el permiso de Android ("toda la música del teléfono"), también lee MediaStore.
 */
@Singleton
class MediaStoreLibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sync: LocalTrackSync,
    private val covers: PhoneCoverCheck,
    private val cards: MemoryCards,
    private val folderReader: FolderLibraryReader,
    private val musicTree: MusicTree,
    private val downloads: StreamingDao,
    private val settings: SettingsRepository,
    private val config: LibraryConfig,
    @ApplicationScope private val appScope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : LibraryScanner {

    private val _state = MutableStateFlow<ScanState>(ScanState.Idle)
    override val state: StateFlow<ScanState> = _state.asStateFlow()

    private val _availableFolders = MutableStateFlow<List<FolderSummary>>(emptyList())
    override val availableFolders: StateFlow<List<FolderSummary>> = _availableFolders.asStateFlow()

    private val _musicFolders = MutableStateFlow<List<MusicFolder>>(emptyList())
    override val musicFolders: StateFlow<List<MusicFolder>> = _musicFolders.asStateFlow()

    private val _phoneAccess = MutableStateFlow(hasPermission())
    override val phoneAccess: StateFlow<Boolean> = _phoneAccess.asStateFlow()

    private val _scanProgress = MutableStateFlow<ScanProgress?>(null)
    override val scanProgress: StateFlow<ScanProgress?> = _scanProgress.asStateFlow()

    private val mutex = Mutex()
    private val watching = AtomicBoolean(false)

    override suspend fun scan(again: Boolean) = toTheEnd { read(again) }

    /**
     * Termina aunque se cierre la pantalla que lo pidió: al salir de Ajustes a media lectura, la carpeta quedaba elegida sin
     * sus canciones, y "Buscando música" se quedaba puesto sin dejar volver a intentarlo.
     */
    private suspend fun toTheEnd(work: suspend () -> Unit) = appScope.async(io) { work() }.await()

    private suspend fun read(again: Boolean = false) {
        // Las portadas van aparte: abren archivos, y la música no las espera.
        readMusic()
        if (hasPermission()) appScope.launch(io) { nullOnFault(ErrorCode.LIBRARY_ARTWORK) { covers.run(again) } }
    }

    private suspend fun readMusic() {
        mutex.withLock {
            val phone = hasPermission()
            _phoneAccess.value = phone
            val current = settings.settings.first()
            _state.value = ScanState.Scanning
            _state.value = try {
                val kept = downloads.keptLocalIds().toSet()
                // Antes y después de leer: si la tarjeta se monta a la mitad, lo leído no la incluye. Cuando termina, MediaStore
                // avisa y se vuelve a revisar todo.
                val cardsReady = PhoneStorage.cardsReady(context)
                val fromPhone = if (phone) PhoneStorage.whenReady({ PhoneStorage.isReady(context) }) { queryMediaStore(kept) } else null
                val phoneKnown = fromPhone != null && cardsReady && PhoneStorage.cardsReady(context)
                val scan = folderReader.read(current.musicFolders, sync.known()) { done, total ->
                    _scanProgress.value = ScanProgress(done, total)
                }
                val all = LocalTrackSync.merge(fromPhone.orEmpty(), scan.tracks)
                _musicFolders.value = scan.folders
                _availableFolders.value = LocalTrackSync.foldersOf(all)
                val visible = all.filterNot { LocalTrackSync.isExcluded(it.folder, current.excludedFolders) }
                // Sin permiso, sin almacenamiento o tarjeta montados, o sin acceso a una carpeta no se sabe qué hay ahí: no es
                // lo mismo que si se hubiera borrado.
                val away = if (phoneKnown) cards.away(sync.volumes(), PhoneStorage.mounted(context)) else emptySet()
                sync.replace(visible, away) { uri ->
                    (!phoneKnown && uri.startsWith(MEDIA_STORE_URI)) || scan.lost.any(uri::startsWith)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Se traduce a un error tipado que la UI sabe mostrar; el detalle no le sirve al usuario.
                e: SecurityException,
            ) {
                Faults.note(ErrorCode.LIBRARY_SCAN, e)
                ScanState.Failed(AppError.PermissionDenied)
            } catch (
                // Base de datos, almacenamiento lleno, MediaStore que falla…: se avisa y se puede reintentar. Leer la música
                // nunca debe cerrar la app ni dejar de vigilar los cambios.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                Faults.note(ErrorCode.LIBRARY_SCAN, e)
                ScanState.Failed(AppError.Unexpected(e.message))
            } finally {
                _scanProgress.value = null
            }
        }
    }

    override suspend fun addFolder(uri: String) = toTheEnd {
        musicTree.grant(uri)
        settings.setMusicFolders(settings.settings.first().musicFolders + uri)
        read()
    }

    override suspend fun removeFolder(uri: String) = toTheEnd {
        settings.setMusicFolders(settings.settings.first().musicFolders - uri)
        musicTree.release(uri)
        read()
    }

    override suspend fun replaceFolder(old: String, new: String) = toTheEnd {
        musicTree.grant(new)
        settings.setMusicFolders(settings.settings.first().musicFolders - old + new)
        if (old != new) musicTree.release(old)
        read()
    }

    @OptIn(FlowPreview::class)
    override fun startWatching() {
        if (!watching.compareAndSet(false, true)) return
        mediaStoreChanges()
            .debounce(config.rescanDebounce)
            .onEach { scan() }
            .launchIn(appScope)
    }

    private fun mediaStoreChanges() = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        context.contentResolver.registerContentObserver(collectionUri(), true, observer)
        awaitClose { context.contentResolver.unregisterContentObserver(observer) }
    }

    private fun hasPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun collectionUri(): Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    } else {
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    }

    // Las columnas nuevas solo se piden en la versión que las tiene (ver los if de abajo).
    @SuppressLint("InlinedApi")
    private fun projection(withAudioDetails: Boolean): Array<String> = buildList {
        add(MediaStore.Audio.Media._ID)
        add(MediaStore.Audio.Media.TITLE)
        add(MediaStore.Audio.Media.ARTIST)
        add(MediaStore.Audio.Media.ALBUM)
        add(MediaStore.Audio.Media.ALBUM_ID)
        add(MediaStore.Audio.Media.DURATION)
        add(MediaStore.Audio.Media.TRACK)
        add(MediaStore.Audio.Media.YEAR)
        add(MediaStore.Audio.Media.MIME_TYPE)
        add(MediaStore.Audio.Media.DISPLAY_NAME)
        add(MediaStore.Audio.Media.SIZE)
        add(MediaStore.Audio.Media.DATE_ADDED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            add(MediaStore.Audio.Media.RELATIVE_PATH)
            add(MediaStore.Audio.Media.VOLUME_NAME)
        } else {
            @Suppress("DEPRECATION")
            add(MediaStore.Audio.Media.DATA)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            add(MediaStore.Audio.Media.GENRE)
            add(MediaStore.Audio.Media.BITRATE)
        }
        if (withAudioDetails && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            add(MediaStore.Audio.Media.BITS_PER_SAMPLE)
            add(MediaStore.Audio.Media.SAMPLERATE)
        }
    }.toTypedArray()

    /**
     * Una descarga de Surco o de la otra versión (estable y Exp tienen cada una su carpeta): no es música del teléfono.
     * Las propias saldrían dos veces y las ajenas se verían como si fueran de esta. Nunca esconde lo que está en [kept].
     */
    private fun Cursor.isDownload(kept: Set<String>): Boolean = SURCO_FOLDER.containsMatchIn(folderOf().orEmpty()) &&
        DownloadNames.isDownload(string(MediaStore.Audio.Media.DISPLAY_NAME).orEmpty()) &&
        string(MediaStore.Audio.Media._ID) !in kept

    private fun queryMediaStore(kept: Set<String>): List<TrackEntity> {
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val args = arrayOf(config.minTrackDuration.inWholeMilliseconds.toString())
        val resolver = context.contentResolver
        val cursor = try {
            resolver.query(collectionUri(), projection(withAudioDetails = true), selection, args, null)
        } catch (_: IllegalArgumentException) {
            // Hay Android 14 que anuncian estas columnas y las rechazan: sin ellas solo se pierde un dato opcional.
            resolver.query(collectionUri(), projection(withAudioDetails = false), selection, args, null)
        }
        // Null: MediaStore no contestó (se está reiniciando o actualizando). No es un teléfono sin música: se vuelve a intentar.
        requireNotNull(cursor) { "MediaStore no contestó" }
        return cursor.use { c -> buildList { while (c.moveToNext()) if (!c.isDownload(kept)) add(c.toTrackEntity()) } }
    }

    // Si una columna no está en la proyección (Android viejo), getColumnIndex da -1 y el valor queda en null.
    @SuppressLint("InlinedApi")
    private fun Cursor.toTrackEntity(): TrackEntity {
        val id = long(MediaStore.Audio.Media._ID)!!
        val albumId = long(MediaStore.Audio.Media.ALBUM_ID)
        val durationMs = long(MediaStore.Audio.Media.DURATION) ?: 0
        val sizeBytes = long(MediaStore.Audio.Media.SIZE)
        val bitrateKbps = int(MediaStore.Audio.Media.BITRATE)?.takeIf { it > 0 }?.div(BITS_PER_KILOBIT)
            ?: QualityClassifier.estimateBitrateKbps(sizeBytes, durationMs)
        val bitDepth = int(MediaStore.Audio.Media.BITS_PER_SAMPLE)?.takeIf { it > 0 }
        return TrackEntity(
            source = TrackSource.LOCAL.key,
            sourceId = id.toString(),
            uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString(),
            // Algunos archivos traen un espacio antes del nombre: esas canciones salían primeras en la lista A–Z.
            title = string(MediaStore.Audio.Media.TITLE).orEmpty().trim(),
            artist = string(MediaStore.Audio.Media.ARTIST).cleanUnknown(),
            album = string(MediaStore.Audio.Media.ALBUM).cleanUnknown(),
            albumId = albumId,
            durationMs = durationMs,
            trackNumber = int(MediaStore.Audio.Media.TRACK)?.takeIf { it > 0 },
            year = int(MediaStore.Audio.Media.YEAR)?.takeIf { it > 0 },
            genre = string(MediaStore.Audio.Media.GENRE)?.trim()?.takeIf { it.isNotEmpty() },
            folder = folderOf(),
            mimeType = LocalTrackSync.refineMimeType(
                string(MediaStore.Audio.Media.MIME_TYPE),
                string(MediaStore.Audio.Media.DISPLAY_NAME),
                bitDepth,
                bitrateKbps,
            ),
            bitrateKbps = bitrateKbps,
            sampleRateHz = int(MediaStore.Audio.Media.SAMPLERATE)?.takeIf { it > 0 },
            bitDepth = bitDepth,
            sizeBytes = sizeBytes,
            artworkUri = albumId?.let(PhoneCover::unchecked),
            dateAdded = long(MediaStore.Audio.Media.DATE_ADDED) ?: 0,
            volume = volumeOf(),
        )
    }

    private fun Cursor.volumeOf(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        string(MediaStore.Audio.Media.VOLUME_NAME)
    } else {
        @Suppress("DEPRECATION")
        string(MediaStore.Audio.Media.DATA)?.let(PhoneStorage::volumeOf)
    }

    private fun Cursor.folderOf(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        string(MediaStore.Audio.Media.RELATIVE_PATH)
    } else {
        @Suppress("DEPRECATION")
        string(MediaStore.Audio.Media.DATA)?.substringBeforeLast('/', missingDelimiterValue = "")?.plus('/')
    }

    private fun Cursor.index(column: String): Int = getColumnIndex(column)

    private fun Cursor.string(column: String): String? = index(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)

    private fun Cursor.long(column: String): Long? = index(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)

    private fun Cursor.int(column: String): Int? = index(column).takeIf { it >= 0 && !isNull(it) }?.let(::getInt)

    private fun String?.cleanUnknown(): String = if (this == null || this == MediaStore.UNKNOWN_STRING) "" else trim()

    private companion object {
        val SURCO_FOLDER = Regex("(^|/)(Surco|Sonora)( Exp)?/(Descargas/|downloads/)?$")
        const val BITS_PER_KILOBIT = 1000
        const val MEDIA_STORE_URI = "content://media/"
    }
}
