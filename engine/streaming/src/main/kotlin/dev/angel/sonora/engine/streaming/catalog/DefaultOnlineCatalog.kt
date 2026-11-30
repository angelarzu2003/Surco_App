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
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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

    /** Resultados recientes por texto: volver atrás o reescribir lo mismo responde al instante. */
    private val searchCache = object : LinkedHashMap<String, Pair<Long, OnlineSearchResults>>(SEARCH_CACHE_SIZE, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, OnlineSearchResults>>?) = size > SEARCH_CACHE_SIZE
    }

    override suspend fun search(query: String): OnlineSearchResults = searchProgressive(query).last()

    override fun searchProgressive(query: String): Flow<OnlineSearchResults> = channelFlow {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            send(OnlineSearchResults.empty(query))
            return@channelFlow
        }
        if (!network.canStream.value) {
            send(OnlineSearchResults(query, emptyMap(), offline = true))
            return@channelFlow
        }
        val current = settings.get()
        val sources = sourcesFor(current)
        val cacheKey = "${sources.joinToString { it.key }}|${trimmed.lowercase()}"
        cached(cacheKey)?.let {
            send(it.copy(query = query))
            return@channelFlow
        }
        // Cada fuente responde por su lado: en cuanto llega una se muestra, sin esperar a la más lenta.
        val answers = Channel<Pair<TrackSource, List<RemoteTrack>?>>(Channel.UNLIMITED)
        sources.forEach { source ->
            launch { answers.send(source to firstAnswer(source, current) { it.search(trimmed, config.searchLimitPerSource) }) }
        }
        val results = mutableListOf<Pair<TrackSource, List<RemoteTrack>?>>()
        repeat(sources.size) {
            results += answers.receive()
            val partial = assemble(query, trimmed, results)
            if (results.size < sources.size) {
                if (!partial.isEmpty) send(partial)
            } else {
                // Solo se recuerda si respondieron todas: así "Reintentar" vuelve a preguntar a la que falló.
                if (partial.failed.isEmpty()) remember(cacheKey, partial)
                send(partial)
            }
        }
        if (sources.isEmpty()) send(OnlineSearchResults(query, emptyMap()))
    }

    private fun assemble(query: String, trimmed: String, results: List<Pair<TrackSource, List<RemoteTrack>?>>): OnlineSearchResults {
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

    private fun cached(key: String): OnlineSearchResults? = synchronized(searchCache) {
        val (savedAt, results) = searchCache[key] ?: return null
        if (System.currentTimeMillis() - savedAt > SEARCH_CACHE_TTL_MS) {
            searchCache.remove(key)
            null
        } else {
            results
        }
    }

    private fun remember(key: String, results: OnlineSearchResults) = synchronized(searchCache) {
        searchCache[key] = System.currentTimeMillis() to results
    }

    override suspend fun trending(source: TrackSource, genre: ExploreGenre?): List<RemoteTrack> {
        if (!network.canStream.value) throw OfflineException()
        return firstAnswer(source, settings.get()) { it.trending(genre, config.trendingLimit) }
            ?: throw IOException("No se pudieron cargar las tendencias de ${source.key}")
    }

    override suspend fun searchIn(source: TrackSource, query: String): List<RemoteTrack>? {
        if (!network.canStream.value || query.isBlank()) return null
        return firstAnswer(source, settings.get()) { it.search(query.trim(), config.searchLimitPerSource) }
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

    /**
     * Prueba los proveedores de la fuente (mejor puntaje primero); null si ninguno respondió. Si el primero no
     * contesta en [HEDGE_DELAY_MS], el siguiente arranca en paralelo y gana el que responda antes.
     */
    private suspend fun firstAnswer(
        source: TrackSource,
        current: StreamingSettings,
        call: suspend (SourceProvider) -> List<RemoteTrack>,
    ): List<RemoteTrack>? {
        val candidates = providers.filter { it.id.source == source && it.isEnabled(current) }.associateBy { it.id }
        val order = health.order(candidates.keys.toList())
        if (order.isEmpty()) return null
        return coroutineScope {
            val answers = Channel<List<RemoteTrack>?>(Channel.UNLIMITED)
            var launched = 0
            var finished = 0
            fun launchNext() {
                val provider = candidates.getValue(order[launched++])
                launch { answers.send(tryProvider(provider, call)) }
            }
            launchNext()
            var answer: List<RemoteTrack>? = null
            while (answer == null && (finished < launched || launched < order.size)) {
                if (finished == launched) {
                    launchNext()
                    continue
                }
                val received = if (launched < order.size) {
                    withTimeoutOrNull(HEDGE_DELAY_MS) { Answer(answers.receive()) }
                } else {
                    Answer(answers.receive())
                }
                if (received == null) {
                    launchNext()
                } else {
                    finished++
                    answer = received.tracks
                }
            }
            coroutineContext.cancelChildren()
            answer
        }
    }

    private class Answer(val tracks: List<RemoteTrack>?)

    private suspend fun tryProvider(provider: SourceProvider, call: suspend (SourceProvider) -> List<RemoteTrack>): List<RemoteTrack>? =
        try {
            withTimeout(config.requestTimeout) { call(provider) }
        } catch (e: CancellationException) {
            // withTimeout lanza una CancellationException propia: se trata como fallo de este proveedor.
            if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            null
        } catch (
            @Suppress("TooGenericExceptionCaught") _: Exception,
        ) {
            null
        }

    private fun sourcesFor(current: StreamingSettings): Set<TrackSource> = providers
        .filter { it.isEnabled(current) }
        .mapNotNull { it.id.source }
        .toSortedSet(compareBy { it.ordinal })

    private companion object {
        const val SEARCH_CACHE_SIZE = 40
        const val SEARCH_CACHE_TTL_MS = 10 * 60 * 1000L
        const val HEDGE_DELAY_MS = 1_200L
        const val LOAD_FACTOR = 0.75f
    }
}
