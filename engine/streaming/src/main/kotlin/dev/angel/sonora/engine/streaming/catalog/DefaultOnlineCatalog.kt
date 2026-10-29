package dev.angel.sonora.engine.streaming.catalog

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.model.ExploreGenre
import dev.angel.sonora.core.domain.model.OnlineSearchResults
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SearchRelevance
import dev.angel.sonora.core.domain.model.StreamingSettings
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.RemoteTrackRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.core.domain.streaming.OnlineCatalog
import dev.angel.sonora.core.domain.streaming.SourceProvider
import dev.angel.sonora.engine.streaming.chain.OfflineException
import dev.angel.sonora.engine.streaming.chain.ProviderHealth
import dev.angel.sonora.engine.streaming.provider.CurrentSettings
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Busca en todas las fuentes activas a la vez. Para YouTube prueba sus planes en orden de puntaje y se
 * queda con el primero que responda.
 */
@Singleton
class DefaultOnlineCatalog @Inject constructor(
    private val providers: Set<@JvmSuppressWildcards SourceProvider>,
    private val settings: CurrentSettings,
    private val remoteTracks: RemoteTrackRepository,
    private val health: ProviderHealth,
    private val config: StreamingConfig,
    private val network: NetworkStatus,
) : OnlineCatalog {

    override val availableSources: Flow<Set<TrackSource>> = settings.flow.map(::sourcesFor)

    override suspend fun search(query: String): OnlineSearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return OnlineSearchResults.empty(query)
        if (!network.canStream.value) return OnlineSearchResults(query, emptyMap(), offline = true)
        val current = settings.get()
        val results = coroutineScope {
            sourcesFor(current).map { source ->
                async { source to firstAnswer(source, current) { it.search(trimmed, config.searchLimitPerSource) } }
            }.awaitAll()
        }
        // Lo que es del artista buscado va primero: dentro de cada fuente y entre fuentes (la de mejor resultado arriba).
        val ranked = results.mapNotNull { (source, tracks) ->
            tracks?.let { source to SearchRelevance.rank(it, trimmed, RemoteTrack::title, RemoteTrack::artist) }
        }.sortedByDescending { (_, tracks) ->
            tracks.firstOrNull()?.let { SearchRelevance.score(trimmed, it.title, it.artist) } ?: -1
        }
        return OnlineSearchResults(
            query = query,
            bySource = ranked.toMap(),
            failed = results.filter { it.second == null }.map { it.first }.toSet(),
        )
    }

    override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> {
        if (!network.canStream.value) throw OfflineException()
        return firstAnswer(source, settings.get()) { it.trending(genre, config.trendingLimit) }
            ?: throw IOException("No se pudieron cargar las tendencias de ${source.key}")
    }

    override suspend fun save(tracks: List<RemoteTrack>): List<Track> = remoteTracks.upsert(tracks)

    /** Prueba los proveedores de la fuente (mejor puntaje primero); null si ninguno respondió. */
    override suspend fun suggestions(query: String): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || !network.canStream.value) return emptyList()
        val current = settings.get()
        // Las sugerencias son un extra: el primer proveedor que conteste rápido; si ninguno, nada.
        for (provider in providers.filter { it.isEnabled(current) }) {
            val found = try {
                withTimeoutOrNull(config.suggestionTimeoutMs) { provider.suggestions(trimmed) }.orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (
                // NewPipe lanza ExtractionException (no es IOException): cualquier fallo deja sin sugerencias.
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                emptyList()
            }
            if (found.isNotEmpty()) return found.take(config.suggestionLimit)
        }
        return emptyList()
    }

    private suspend fun firstAnswer(
        source: TrackSource,
        current: StreamingSettings,
        call: suspend (SourceProvider) -> List<RemoteTrack>,
    ): List<RemoteTrack>? {
        val candidates = providers.filter { it.id.source == source && it.isEnabled(current) }.associateBy { it.id }
        for (id in health.order(candidates.keys.toList())) {
            try {
                return withTimeout(config.requestTimeout) { call(candidates.getValue(id)) }
            } catch (e: CancellationException) {
                // withTimeout lanza una CancellationException propia: se trata como fallo de este proveedor.
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") _: Exception,
            ) {
                // Siguiente proveedor.
            }
        }
        return null
    }

    private fun sourcesFor(current: StreamingSettings): Set<TrackSource> = providers
        .filter { it.isEnabled(current) }
        .mapNotNull { it.id.source }
        .toSortedSet(compareBy { it.ordinal })
}
