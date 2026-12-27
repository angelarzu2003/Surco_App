package dev.angel.sonora.core.data.library

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.net.toUri
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.data.di.IoDispatcher
import dev.angel.sonora.core.database.entity.TrackEntity
import dev.angel.sonora.core.domain.config.LibraryConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.FolderVolume
import dev.angel.sonora.core.domain.model.MusicFolder
import dev.angel.sonora.core.domain.model.QualityClassifier
import dev.angel.sonora.core.domain.model.TrackSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Un archivo de audio dentro de una carpeta elegida, antes de leer sus etiquetas. */
data class AudioDocument(
    val uri: String,
    val name: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val modifiedMs: Long,
    /** Ruta relativa como la de MediaStore ("Music/Rock/"); null si está en la raíz o el proveedor no la expone. */
    val folder: String?,
)

/** Lo que dicen las etiquetas de un archivo. Null donde no hay dato. */
data class AudioTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val durationMs: Long = 0,
    val trackNumber: Int? = null,
    val year: Int? = null,
    val genre: String? = null,
    val mimeType: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val artwork: ByteArray? = null,
)

/** El árbol de carpetas que el usuario autorizó (Storage Access Framework). */
interface MusicTree {
    fun hasAccess(tree: String): Boolean
    fun grant(tree: String)
    fun release(tree: String)
    fun describe(tree: String): Pair<String, FolderVolume>

    /**
     * Todos los archivos de audio debajo de [tree]. Lanza SecurityException si ya no hay permiso e IllegalArgumentException
     * si no se puede leer (tarjeta fuera, carpeta borrada): no es lo mismo que una carpeta vacía.
     */
    fun audioDocuments(tree: String): List<AudioDocument>
}

interface AudioTagReader {
    /** Lee las etiquetas; las de un archivo ilegible vienen vacías y la canción se nombra por su archivo. */
    fun read(document: AudioDocument): AudioTags
}

/** Portadas que traen los archivos: el selector del sistema no da la carátula de álbum de MediaStore. */
interface EmbeddedArtwork {
    /** Guarda la imagen (una sola vez por [key]) y devuelve su URI; null si no es una imagen o no hay espacio. */
    fun save(key: String, bytes: ByteArray): String?

    /** Borra las que ya ninguna canción usa. */
    fun prune(keep: Set<String>)
}

/** Lo que encontró un escaneo: las canciones, cada carpeta con su cuenta y las que ya no se pueden leer. */
data class FolderScan(val tracks: List<TrackEntity>, val folders: List<MusicFolder>, val lost: Set<String>)

/**
 * Lee las carpetas elegidas: recorre cada árbol y lee las etiquetas solo de los archivos nuevos o modificados (por tamaño
 * y fecha), así abrir la app con miles de canciones ya vistas casi no cuesta. Un archivo que no se puede leer se salta.
 */
class FolderLibraryReader @Inject constructor(
    private val tree: MusicTree,
    private val tags: AudioTagReader,
    private val artwork: EmbeddedArtwork,
    private val config: LibraryConfig,
    @IoDispatcher private val io: CoroutineDispatcher,
) {

    suspend fun read(
        roots: Set<String>,
        known: Map<String, TrackEntity>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): FolderScan {
        val lost = HashSet<String>()
        val byRoot = LinkedHashMap<String, List<AudioDocument>>()
        roots.forEach { root ->
            val documents = if (tree.hasAccess(root)) listing(root) else null
            if (documents == null) lost += root else byRoot[root] = documents
        }
        val documents = byRoot.values.flatten().distinctBy { sourceIdOf(it.uri) }
        val fresh = documents.count { reusable(it, known) == null }
        val done = AtomicInteger()
        val tracks = readAll(documents, known, fresh, done, onProgress)
        val present = tracks.mapTo(HashSet()) { it.sourceId }
        // Con una carpeta sin acceso no se sabe qué sigue vigente: sus portadas se quedan hasta volver a verla.
        if (lost.isEmpty()) artwork.prune(tracks.mapNotNullTo(HashSet()) { it.artworkUri })
        val folders = roots.map { root ->
            val (name, volume) = tree.describe(root)
            val count = byRoot[root].orEmpty().count { sourceIdOf(it.uri) in present }
            MusicFolder(root, name, volume, count, accessLost = root in lost)
        }
        return FolderScan(tracks, folders, lost)
    }

    private fun listing(root: String): List<AudioDocument>? = try {
        tree.audioDocuments(root)
    } catch (
        // Sin permiso, tarjeta fuera, carpeta borrada o un proveedor de archivos que falla: cada uno lanza el suyo.
        @Suppress("TooGenericExceptionCaught") e: RuntimeException,
    ) {
        Faults.note(ErrorCode.LIBRARY_FOLDER, e)
        null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun readAll(
        documents: List<AudioDocument>,
        known: Map<String, TrackEntity>,
        fresh: Int,
        done: AtomicInteger,
        onProgress: (Int, Int) -> Unit,
    ): List<TrackEntity> = coroutineScope {
        val workers = io.limitedParallelism(TAG_WORKERS)
        documents.map { document ->
            // Lo leído antes de distinguir los ALAC también se corrige, sin volver a abrir el archivo.
            reusable(document, known)?.let { same -> async { same.withRealFormat(document.name) } } ?: async(workers) {
                entityOf(document).also { onProgress(done.incrementAndGet(), fresh) }
            }
        }.awaitAll().filter { it.durationMs == 0L || it.durationMs >= config.minTrackDuration.inWholeMilliseconds }
    }

    private fun reusable(document: AudioDocument, known: Map<String, TrackEntity>): TrackEntity? = known[sourceIdOf(document.uri)]?.takeIf {
        it.uri == document.uri && it.sizeBytes == document.sizeBytes && it.dateAdded == document.modifiedMs / MS_PER_SECOND
    }

    private fun entityOf(document: AudioDocument): TrackEntity {
        val read = tags.read(document)
        val (nameArtist, nameTitle) = namesFromFile(document.name)
        val artist = read.artist?.trim().orEmpty().ifEmpty { nameArtist }
        val album = read.album?.trim().orEmpty()
        val albumArtist = read.albumArtist?.trim().orEmpty().ifEmpty { artist }
        val artworkKey = if (album.isNotEmpty()) "$albumArtist|$album" else document.uri
        return TrackEntity(
            source = TrackSource.LOCAL.key,
            sourceId = sourceIdOf(document.uri),
            uri = document.uri,
            title = read.title?.trim().orEmpty().ifEmpty { nameTitle },
            artist = artist,
            album = album,
            albumId = album.takeIf { it.isNotEmpty() }?.let { albumIdOf(albumArtist, it) },
            durationMs = read.durationMs,
            trackNumber = read.trackNumber?.takeIf { it > 0 },
            year = read.year?.takeIf { it > 0 },
            genre = read.genre?.trim()?.takeIf { it.isNotEmpty() },
            folder = document.folder,
            mimeType = read.mimeType ?: document.mimeType,
            bitrateKbps = read.bitrateKbps?.takeIf { it > 0 }
                ?: QualityClassifier.estimateBitrateKbps(document.sizeBytes, read.durationMs),
            sampleRateHz = read.sampleRateHz?.takeIf { it > 0 },
            bitDepth = read.bitDepth?.takeIf { it > 0 },
            sizeBytes = document.sizeBytes,
            artworkUri = read.artwork?.let { artwork.save(artworkKey, it) },
            dateAdded = document.modifiedMs / MS_PER_SECOND,
        ).withRealFormat(document.name)
    }

    private fun TrackEntity.withRealFormat(fileName: String): TrackEntity =
        copy(mimeType = LocalTrackSync.refineMimeType(mimeType, fileName, bitDepth, bitrateKbps))

    companion object {
        private const val TAG_WORKERS = 3
        private const val MS_PER_SECOND = 1000L

        /** Los ids de MediaStore no llegan a esto: un álbum de una carpeta nunca se cruza con uno de MediaStore. */
        private const val ALBUM_ID_BASE = 1L shl 40
        private const val POSITIVE_INT = 0x7FFF_FFFFL

        /** El final del URI, igual que el id de MediaStore: lo que ya usan editar datos y las copias de seguridad. */
        fun sourceIdOf(uri: String): String = uri.substringAfterLast('/')

        fun albumIdOf(albumArtist: String, album: String): Long =
            ALBUM_ID_BASE + ("${albumArtist.lowercase()}|${album.lowercase()}".hashCode().toLong() and POSITIVE_INT)

        /** Sin etiquetas: "Artista - Canción.mp3" o solo el nombre del archivo. */
        fun namesFromFile(name: String): Pair<String, String> {
            val base = name.substringBeforeLast('.').replace('_', ' ').trim()
            val parts = base.split(" - ", limit = 2).map { it.trim() }
            return if (parts.size == 2 && parts.all { it.isNotEmpty() }) parts[0] to parts[1] else "" to base
        }

        /** Ruta relativa desde el id del documento: "primary:Music/Rock/a.mp3" da "Music/Rock/". */
        fun folderOf(documentId: String): String? {
            val relative = documentId.substringAfter(':', missingDelimiterValue = "")
            return relative.substringBeforeLast('/', missingDelimiterValue = "").takeIf { it.isNotEmpty() }?.plus('/')
        }

        private val AUDIO_EXTENSIONS =
            setOf("mp3", "flac", "m4a", "aac", "ogg", "oga", "opus", "wav", "wma", "aiff", "aif", "alac", "ape", "mka")

        fun isAudio(name: String, mimeType: String?): Boolean =
            mimeType?.startsWith("audio/") == true || name.substringAfterLast('.', "").lowercase() in AUDIO_EXTENSIONS
    }
}

/** [MusicTree] con el Storage Access Framework: solo ve lo que el usuario autorizó en el selector del sistema. */
class SafMusicTree @Inject constructor(@ApplicationContext private val context: Context) : MusicTree {
    private val resolver get() = context.contentResolver

    override fun hasAccess(tree: String): Boolean = resolver.persistedUriPermissions.any {
        it.uri.toString() == tree && it.isReadPermission
    }

    override fun grant(tree: String) {
        val uri = tree.toUri()
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (
            // Hay carpetas de solo lectura: basta para escuchar; solo no se podrán corregir etiquetas ni borrar.
            @Suppress("SwallowedException") e: SecurityException,
        ) {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun release(tree: String) {
        val permission = resolver.persistedUriPermissions.firstOrNull { it.uri.toString() == tree } ?: return
        val flags = (if (permission.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
            (if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        resolver.releasePersistableUriPermission(permission.uri, flags)
    }

    override fun describe(tree: String): Pair<String, FolderVolume> {
        val id = DocumentsContract.getTreeDocumentId(tree.toUri())
        val volume = when {
            !tree.contains(EXTERNAL_STORAGE) -> FolderVolume.OTHER
            id.startsWith("primary:") -> FolderVolume.INTERNAL
            else -> FolderVolume.SD_CARD
        }
        val name = id.substringAfter(':').trimEnd('/').substringAfterLast('/').ifEmpty { id.substringBefore(':') }
        return name to volume
    }

    override fun audioDocuments(tree: String): List<AudioDocument> {
        val treeUri = tree.toUri()
        val found = ArrayList<AudioDocument>()
        val pending = ArrayDeque(listOf(DocumentsContract.getTreeDocumentId(treeUri)))
        val visited = HashSet<String>()
        while (pending.isNotEmpty()) {
            val parent = pending.removeLast()
            // Como en la galería: ".nomedia" deja fuera esa carpeta.
            val children = if (visited.add(parent)) childrenOf(treeUri, parent) else emptyList()
            children.takeIf { list -> list.none { it.name == NO_MEDIA } }.orEmpty().forEach { child ->
                when {
                    child.mimeType == DocumentsContract.Document.MIME_TYPE_DIR -> if (!child.name.startsWith('.')) pending.addLast(child.id)

                    FolderLibraryReader.isAudio(child.name, child.mimeType) -> found += AudioDocument(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id).toString(),
                        name = child.name,
                        mimeType = child.mimeType,
                        sizeBytes = child.sizeBytes,
                        modifiedMs = child.modifiedMs,
                        folder = FolderLibraryReader.folderOf(child.id),
                    )
                }
            }
        }
        return found
    }

    private class Child(val id: String, val name: String, val mimeType: String?, val sizeBytes: Long, val modifiedMs: Long)

    private fun childrenOf(treeUri: Uri, parent: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
        // Sin la tarjeta o sin la carpeta, Android contesta null. Tomarlo por "vacía" borraba sus canciones de la
        // biblioteca, y con ellas sus "Me gusta", su lugar en las listas y su historial.
        val cursor = requireNotNull(resolver.query(uri, COLUMNS, null, null, null)) { "La carpeta no se puede leer" }
        return cursor.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getString(COLUMN_ID).orEmpty()
                    if (id.isNotEmpty()) {
                        add(
                            Child(
                                id,
                                c.getString(COLUMN_NAME).orEmpty(),
                                c.getString(COLUMN_MIME),
                                c.getLong(COLUMN_SIZE),
                                c.getLong(COLUMN_MODIFIED),
                            ),
                        )
                    }
                }
            }
        }
    }

    private companion object {
        const val EXTERNAL_STORAGE = "com.android.externalstorage.documents"
        const val NO_MEDIA = ".nomedia"
        const val COLUMN_ID = 0
        const val COLUMN_NAME = 1
        const val COLUMN_MIME = 2
        const val COLUMN_SIZE = 3
        const val COLUMN_MODIFIED = 4
        val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
    }
}

/** Etiquetas con el lector de la plataforma, que conoce todos los formatos que Android reproduce. */
class RetrieverTagReader @Inject constructor(@ApplicationContext private val context: Context) : AudioTagReader {

    override fun read(document: AudioDocument): AudioTags {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, document.uri.toUri())
            fun text(key: Int) = retriever.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            AudioTags(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                durationMs = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                // "3/12" o "3".
                trackNumber = text(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.substringBefore('/')?.trim()?.toIntOrNull(),
                year = (text(MediaMetadataRetriever.METADATA_KEY_YEAR) ?: text(MediaMetadataRetriever.METADATA_KEY_DATE))
                    ?.take(YEAR_DIGITS)?.toIntOrNull(),
                genre = text(MediaMetadataRetriever.METADATA_KEY_GENRE),
                mimeType = text(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
                bitrateKbps = text(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.div(BITS_PER_KILOBIT),
                sampleRateHz = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    text(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                } else {
                    null
                },
                bitDepth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    text(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                } else {
                    null
                },
                artwork = retriever.embeddedPicture,
            )
        } catch (
            // MediaMetadataRetriever lanza RuntimeException con archivos que no entiende: se nombra por su archivo.
            @Suppress("TooGenericExceptionCaught") e: RuntimeException,
        ) {
            Faults.note(ErrorCode.LIBRARY_TAGS, e)
            AudioTags()
        } finally {
            try {
                retriever.release()
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                // Ya se leyó lo que se iba a leer.
            }
        }
    }

    private companion object {
        const val YEAR_DIGITS = 4
        const val BITS_PER_KILOBIT = 1000
    }
}

/** Una imagen reducida por álbum en el almacenamiento privado de la app. */
class FileEmbeddedArtwork internal constructor(private val dir: File) : EmbeddedArtwork {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.filesDir, DIR))

    override fun save(key: String, bytes: ByteArray): String? {
        dir.mkdirs()
        val file = File(dir, "${sha1(key)}.jpg")
        if (file.exists()) return file.toUri().toString()
        val reduced = reduce(bytes) ?: return null
        // Primero a un temporal: varios archivos del mismo álbum se pueden leer a la vez.
        var partial: File? = null
        return try {
            partial = File.createTempFile(file.name, ".part", dir)
            partial.writeBytes(reduced)
            if (!partial.renameTo(file)) partial.delete()
            file.toUri().toString()
        } catch (e: IOException) {
            // Sin espacio: la canción entra sin su portada en vez de parar la lectura de todas.
            Faults.note(ErrorCode.LIBRARY_TAGS, e)
            partial?.delete()
            null
        }
    }

    override fun prune(keep: Set<String>) {
        dir.listFiles()?.filter { it.toUri().toString() !in keep }?.forEach { it.delete() }
    }

    private fun reduce(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE_PX) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val DIR = "embedded_artwork"
        const val MAX_SIDE_PX = 512
        const val JPEG_QUALITY = 85
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class FolderLibraryModule {
    @Binds
    abstract fun musicTree(impl: SafMusicTree): MusicTree

    @Binds
    abstract fun tagReader(impl: RetrieverTagReader): AudioTagReader

    @Binds
    abstract fun embeddedArtwork(impl: FileEmbeddedArtwork): EmbeddedArtwork
}
