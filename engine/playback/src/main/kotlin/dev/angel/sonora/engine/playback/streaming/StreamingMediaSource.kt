package dev.angel.sonora.engine.playback.streaming

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.diagnostics.keepTrying
import dev.angel.sonora.core.domain.model.Download
import dev.angel.sonora.core.domain.model.DownloadState
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.ResolvedStream
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.repository.DownloadStore
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.StartupLog
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Fuente de medios del reproductor. Los URI `sonora://fuente/id` se resuelven al abrirlos con la cadena
 * de respaldo (ADR 0007); el audio pasa por una caché LRU en disco, así repetir una canción no gasta datos.
 */
@OptIn(UnstableApi::class)
@Singleton
class StreamingMediaSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: StreamResolver,
    private val settings: SettingsRepository,
    private val cipher: DownloadCipher,
    private val downloads: DownloadStore,
    private val startup: StartupLog,
) {
    private val scope = backgroundScope(Dispatchers.IO)

    /** Se crea al abrir la primera canción en línea (en el hilo del reproductor, nunca en el principal). */
    private val cacheHolder = lazy {
        val megabytes = runBlocking { settings.settings.first().streaming.cacheSizeMb }
        SimpleCache(
            File(context.cacheDir, CACHE_DIR),
            LeastRecentlyUsedCacheEvictor(megabytes * BYTES_PER_MB),
            StandaloneDatabaseProvider(context),
        ).also { scope.launch { dropDownloaded(downloadedUris(downloads.observeAll().first())) } }
    }
    private val cache: SimpleCache by cacheHolder

    init {
        // Lo descargado se lee de su archivo (Plan 0): su copia en la caché solo ocupaba lugar dos veces.
        scope.launch {
            downloads.observeAll()
                .map(::downloadedUris)
                .distinctUntilChanged()
                .keepTrying()
                .collect { uris -> if (cacheHolder.isInitialized()) dropDownloaded(uris) }
        }
    }

    private fun downloadedUris(list: List<Download>): Set<String> =
        list.filter { it.state == DownloadState.DONE }.mapTo(HashSet()) { it.track.uri }

    private fun dropDownloaded(uris: Set<String>) {
        if (uris.isEmpty()) return
        cache.keys.filter { it.substringBefore(KEY_SEPARATOR) in uris }.forEach { key ->
            try {
                cache.removeResource(key)
            } catch (
                // Una parte que se está leyendo justo ahora se queda; el límite de la caché la sacará después.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") _: RuntimeException,
            ) {
                Unit
            }
        }
    }

    fun factory(): MediaSource.Factory = DefaultMediaSourceFactory(dataSourceFactory()).setLoadErrorHandlingPolicy(RejectedAddressPolicy())

    // Sin agente fijo en la fábrica: Media3 lo pone DESPUÉS de las cabeceras de cada petición y pisaba el que exige
    // cada URL (las de YouTube firmadas para Android/iPhone respondían 403). El agente va en cada DataSpec.
    private val http = DefaultHttpDataSource.Factory()
        .setAllowCrossProtocolRedirects(false)
        .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
        .setReadTimeoutMs(READ_TIMEOUT_MS)

    private fun dataSourceFactory(): DataSource.Factory {
        // Solo lo que llega por HTTP pasa por la caché; archivos locales y descargas se leen directo.
        val cached = DataSource.Factory {
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(http)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
        }
        val plain = DefaultDataSource.Factory(context, cached)
        // Descargas cifradas (opción de Ajustes): se descifran al leer; el resto va directo.
        val routed = DataSource.Factory { RoutingDataSource(plain.createDataSource(), EncryptedFileDataSource(cipher)) }
        return DataSource.Factory { ResolvingDataSource(routed.createDataSource(), SameFileResolver(::resolve)) }
    }

    private fun resolve(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri.toString()
        val (source, sourceId) = RemoteTrack.parseUri(uri) ?: return dataSpec
        val resolved = try {
            runBlocking { resolver.resolve(source, sourceId) }
        } catch (e: CancellationException) {
            throw IOException("Resolución cancelada", e)
        } catch (e: IOException) {
            // Sin red: si la canción quedó completa en la caché, se reproduce desde ahí.
            return cachedFallback(dataSpec, uri) ?: throw e
        }
        val spec = specFor(dataSpec, uri, resolved)
        // Al abrir desde el principio se anota si el comienzo ya estaba guardado (lo que hace que suene al instante).
        val key = spec.key
        if (dataSpec.position == 0L && !resolved.isOffline && key != null) {
            startup.audioCached(source, sourceId, cache.isCached(key, 0, PRELOAD_BYTES))
        }
        return spec
    }

    /**
     * Guarda en la caché del reproductor los primeros [PRELOAD_BYTES] de una canción ya resuelta, con la misma clave y la
     * misma forma de pedirla que usa el reproductor: al tocarla, esos bytes salen del teléfono y empieza a sonar sin
     * esperar la conexión con YouTube. Nada si es una descarga o si ya están. Un fallo no importa: se pide al tocarla.
     * Bloquea (red): se llama dentro de runInterruptible para que cancelar la corte.
     */
    internal fun preloadStart(trackUri: String, resolved: ResolvedStream) {
        if (resolved.isOffline) return
        val spec = specFor(DataSpec.Builder().setUri(trackUri).setLength(PRELOAD_BYTES).build(), trackUri, resolved)
        val key = spec.key ?: return
        if (cache.isCached(key, 0, PRELOAD_BYTES)) return
        val writer = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http).createDataSource()
        try {
            CacheWriter(writer, spec, null, null).cache()
        } catch (e: IOException) {
            // Sin red, URL vencida o se canceló: al tocarla se pide como siempre.
            Faults.note(ErrorCode.PLAY_PREPARE_NEXT, e)
        }
    }

    /**
     * Para transmitir a otro aparato (DLNA): un lector con la misma caché, descifrado y cabeceras que el reproductor.
     * Se usa con [castSpec]; las URI locales (`content://`) se leen tal cual.
     */
    fun castDataSource(): DataSource = dataSourceFactory().createDataSource()

    /** Lo que se lee de [trackUri] desde [position] cuando la cadena ya eligió [resolved] (un formato que el aparato entiende). */
    fun castSpec(trackUri: String, resolved: ResolvedStream, position: Long): DataSpec =
        specFor(DataSpec.Builder().setUri(trackUri).setPosition(position).build(), trackUri, resolved)

    private fun specFor(dataSpec: DataSpec, uri: String, resolved: ResolvedStream): DataSpec {
        val candidate = resolved.candidate
        if (resolved.isOffline) return dataSpec.buildUpon().setUri(candidate.url.toUri()).setKey(null).build()
        val url = candidate.url.toUri()
        val builder = dataSpec.buildUpon()
            .setUri(url)
            .setKey(cacheKey(uri, candidate))
            // El agente propio solo si la fuente no pide uno.
            .setHttpRequestHeaders(mapOf(USER_AGENT_HEADER to USER_AGENT) + dataSpec.httpRequestHeaders + candidate.headers)
        // Audio de YouTube que entregó NewPipe: se pide como lo pide su app, con POST y el cuerpo "x\0" (lo que manda
        // el reproductor de YouTube); con GET muchas de esas URLs responden 403 o se frenan. yt-dlp y el cliente de
        // iPhone (planes B y C) traen su propio agente y funcionan con GET, como en yt-dlp.
        if (candidate.provider == ProviderId.NEWPIPE && isYouTubePlayback(url)) {
            builder.setHttpMethod(DataSpec.HTTP_METHOD_POST).setHttpBody(YOUTUBE_POST_BODY)
        }
        return builder.build()
    }

    private fun cachedFallback(dataSpec: DataSpec, uri: String): DataSpec? {
        val key = cache.keys.firstOrNull { key ->
            key.startsWith("$uri$KEY_SEPARATOR") && cache.getCachedSpans(key).isNotEmpty() &&
                cache.getContentMetadata(key).get(CONTENT_LENGTH_KEY, -1L).let { length ->
                    length > 0 && cache.isCached(key, 0, length)
                }
        } ?: return null
        return dataSpec.buildUpon().setUri(OFFLINE_PLACEHOLDER.toUri()).setKey(key).build()
    }

    private companion object {
        const val CACHE_DIR = "media"
        const val BYTES_PER_MB = 1024L * 1024L
        const val KEY_SEPARATOR = "|"
        const val CONTENT_LENGTH_KEY = "exo_len"

        /** Nunca se pide: CacheDataSource sirve todo desde la caché. */
        const val OFFLINE_PLACEHOLDER = "https://offline.invalid/"
        const val USER_AGENT = "Surco/2.0 (Android; ExoPlayer)"
        const val USER_AGENT_HEADER = "User-Agent"
        const val CONNECT_TIMEOUT_MS = 6_000
        const val READ_TIMEOUT_MS = 10_000

        /**
         * Lo que se guarda por adelantado de cada canción: 256 KB son unos 12 s de Opus a 160 kbps, de sobra para que el
         * reproductor arranque (le bastan 150 ms) mientras pide el resto. Pocos datos aunque se precarguen varias.
         */
        const val PRELOAD_BYTES = 256L * 1024
        val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0)

        fun isYouTubePlayback(url: Uri): Boolean =
            url.host?.endsWith(".googlevideo.com") == true && url.path?.startsWith("/videoplayback") == true

        /**
         * La clave incluye proveedor y formato: si un plan falla a mitad de canción y otro entrega un archivo
         * distinto, no se mezclan bytes de dos codificaciones.
         */
        fun cacheKey(uri: String, candidate: StreamCandidate): String =
            listOf(uri, candidate.provider.key, candidate.mimeType.orEmpty(), candidate.bitrateKbps ?: 0).joinToString(KEY_SEPARATOR)
    }
}
