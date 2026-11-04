package dev.angel.sonora.engine.playback.streaming

import android.content.Context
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
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.StreamCandidate
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.StreamResolver
import dev.angel.sonora.core.security.DownloadCipher
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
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
) {
    /** Se crea al abrir la primera canción en línea (en el hilo del reproductor, nunca en el principal). */
    private val cache: SimpleCache by lazy {
        val megabytes = runBlocking { settings.settings.first().streaming.cacheSizeMb }
        SimpleCache(
            File(context.cacheDir, CACHE_DIR),
            LeastRecentlyUsedCacheEvictor(megabytes * BYTES_PER_MB),
            StandaloneDatabaseProvider(context),
        )
    }

    fun factory(): MediaSource.Factory = DefaultMediaSourceFactory(dataSourceFactory())

    private fun dataSourceFactory(): DataSource.Factory {
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(false)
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
        return ResolvingDataSource.Factory(routed, ::resolve)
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
        val candidate = resolved.candidate
        if (resolved.isOffline) return dataSpec.buildUpon().setUri(candidate.url.toUri()).setKey(null).build()
        return dataSpec.buildUpon()
            .setUri(candidate.url.toUri())
            .setKey(cacheKey(uri, candidate))
            .setHttpRequestHeaders(dataSpec.httpRequestHeaders + candidate.headers)
            .build()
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
        const val USER_AGENT = "Sonora/0.1 (Android; ExoPlayer)"

        /**
         * La clave incluye proveedor y formato: si un plan falla a mitad de canción y otro entrega un archivo
         * distinto, no se mezclan bytes de dos codificaciones.
         */
        fun cacheKey(uri: String, candidate: StreamCandidate): String =
            listOf(uri, candidate.provider.key, candidate.mimeType.orEmpty(), candidate.bitrateKbps ?: 0).joinToString(KEY_SEPARATOR)
    }
}
