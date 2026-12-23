package dev.angel.sonora.engine.streaming.lyrics

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.CachedLyrics
import dev.angel.sonora.core.domain.model.LrcParser
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.domain.model.LyricsSource
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.repository.EmbeddedLyricsSource
import dev.angel.sonora.core.domain.repository.LyricsCache
import dev.angel.sonora.core.domain.repository.LyricsRepository
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.domain.streaming.NetworkStatus
import dev.angel.sonora.engine.streaming.chain.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * La letra del archivo y, si no trae, la de las fuentes en línea en el orden de Ajustes. Gana la que trae el tiempo de
 * cada palabra (el resaltado avanza con la voz); si no hay, la primera con tiempos por línea y, al final, la de solo
 * texto. Se guarda en Room para verla sin red; si no hay letra se recuerda un día para no preguntar cada vez que suena
 * (antes, una semana: una letra recién subida tardaba en aparecer). "Buscar de nuevo" ([refresh]) pregunta en ese momento.
 */
@Singleton
class ChainedLyricsRepository @Inject constructor(
    private val cache: LyricsCache,
    private val network: NetworkStatus,
    private val clock: Clock,
    private val embedded: EmbeddedLyricsSource,
    private val settings: SettingsRepository,
    providers: Set<@JvmSuppressWildcards OnlineLyricsProvider>,
) : LyricsRepository {

    private val providers = providers.associateBy { it.source }

    override suspend fun get(track: Track): Lyrics? = load(track, force = false)

    override suspend fun refresh(track: Track): Lyrics? = load(track, force = true)

    private suspend fun load(track: Track, force: Boolean): Lyrics? {
        val cached = cache.get(track.id)
        if (cached?.found == true) return (betterThan(cached, track, force) ?: cached).toLyrics()
        val askOnline = force || cached == null || clock.nowMs() - cached.fetchedAtMs > RETRY_MISSING.inWholeMilliseconds

        // Primero la letra que trae el propio archivo: funciona sin red, es la que eligió quien lo etiquetó y se
        // vuelve a mirar aunque antes no hubiera letra (leerla es local y el archivo pudo re-etiquetarse).
        val entry = fromFile(track) ?: if (askOnline && network.canStream.value) fromOnline(track) else null
        return (entry ?: cached)?.toLyrics()
    }

    /**
     * Una letra sin tiempos (o sin los de cada palabra) guardada hace [RETRY_PLAIN] se busca otra vez: la mejor pudo
     * fallar ese día o subirse después. Las guardadas por línea antes de [WORDS_SINCE_MS], enseguida: entonces no se
     * buscaban por palabra. La que trae el archivo no se toca (la eligió quien lo etiquetó). null si no hay nada mejor.
     */
    private suspend fun betterThan(cached: CachedLyrics, track: Track, force: Boolean): CachedLyrics? {
        val due = force || clock.nowMs() - cached.fetchedAtMs > RETRY_PLAIN.inWholeMilliseconds ||
            (cached.quality() == LINES && cached.fetchedAtMs < WORDS_SINCE_MS)
        val improvable = !cached.isFinal() && cached.source != LyricsSource.EMBEDDED
        if (!improvable || !due || !network.canStream.value) return null
        val search = if (cached.quality() == LINES) {
            // Ya hay una que sirve: la pantalla no la espera más que esto.
            withTimeoutOrNull(WORDS_WAIT) { searchOnline(track, LINES) } ?: return null
        } else {
            searchOnline(track)
        }
        val better = search.best?.takeIf { it.quality() > cached.quality() }
        // Sin nada mejor se queda la de antes, y no se vuelve a preguntar en unos días (salvo que una fuente fallara).
        val keep = better ?: cached.copy(fetchedAtMs = clock.nowMs()).takeUnless { search.someFailed }
        keep?.let { cache.put(track.id, it) }
        return better
    }

    private suspend fun fromFile(track: Track): CachedLyrics? {
        val text = embedded.read(track) ?: return null
        val synced = text.takeIf { LrcParser.parse(it).isNotEmpty() }
        val plain = text.takeIf { synced == null }
        val entry = CachedLyrics(synced, plain, instrumental = false, found = true, clock.nowMs(), LyricsSource.EMBEDDED)
        cache.put(track.id, entry)
        return entry
    }

    /** `null` si no se encontró y alguna fuente no respondió: no se guarda nada y se intentará la próxima vez. */
    private suspend fun fromOnline(track: Track): CachedLyrics? {
        val search = searchOnline(track)
        val missing = CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = clock.nowMs())
        return (search.best ?: missing.takeUnless { search.someFailed || search.nobodyAsked })?.also { cache.put(track.id, it) }
    }

    private class Search(val best: CachedLyrics?, val someFailed: Boolean, val nobodyAsked: Boolean)

    /** [atLeast]: la calidad de la que ya se tiene. Con una por línea a la mano, no se espera mucho por la de palabras. */
    private suspend fun searchOnline(track: Track, atLeast: Int = NOTHING): Search {
        var best: CachedLyrics? = null
        var someFailed = false
        val order = settings.settings.first().lyricsSources.mapNotNull(providers::get)
            // Si solo faltan los tiempos por palabra, primero quien los suele traer: el tiempo de espera es corto.
            .let { found -> if (atLeast == LINES) found.sortedByDescending { it.source == LyricsSource.LYRICS_PLUS } else found }
        for (provider in order) {
            val answer = ask(provider, track, canWait = maxOf(atLeast, best?.quality() ?: NOTHING) < LINES)
            if (answer == null) someFailed = true
            val entry = answer?.lyrics?.let { found ->
                CachedLyrics(found.syncedLrc, found.plain, found.instrumental, found = true, clock.nowMs(), provider.source)
            }
            if (entry != null && entry.quality() > (best?.quality() ?: NOTHING)) best = entry
            if (best?.isFinal() == true) break
        }
        return Search(best, someFailed, nobodyAsked = order.isEmpty())
    }

    /** null si [provider] no respondió (o no a tiempo: sin [canWait] ya hay una letra que sirve). */
    private suspend fun ask(provider: OnlineLyricsProvider, track: Track, canWait: Boolean): Answer? = try {
        if (canWait) Answer(provider.find(track)) else withTimeoutOrNull(WORDS_WAIT) { Answer(provider.find(track)) }
    } catch (e: CancellationException) {
        throw e
    } catch (
        // Sin red, caída o con una página en vez de la letra (portal de un Wi-Fi público): se prueba la siguiente.
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.LYRICS_SEARCH, e)
        null
    }

    /** Distingue "no la tiene" (null adentro) de "no respondió a tiempo". */
    private class Answer(val lyrics: FoundLyrics?)

    /** Ya no hay nada mejor que buscar en las demás fuentes. */
    private fun CachedLyrics.isFinal(): Boolean = quality() == WORDS

    private fun CachedLyrics.quality(): Int {
        val lrc = syncedLrc
        return when {
            instrumental -> WORDS
            lrc.isNullOrBlank() -> TEXT
            LrcParser.hasWordTimes(lrc) -> WORDS
            else -> LINES
        }
    }

    private fun CachedLyrics.toLyrics(): Lyrics? {
        if (!found) return null
        return Lyrics(synced = syncedLrc?.let(LrcParser::parse).orEmpty(), plain = plain, instrumental = instrumental, source = source)
    }

    private companion object {
        val RETRY_MISSING = 1.days
        val RETRY_PLAIN = 3.days
        val WORDS_WAIT = 2500.milliseconds

        /** 24/12/2026: desde aquí se busca también el tiempo de cada palabra. */
        const val WORDS_SINCE_MS = 1_798_070_400_000L

        const val NOTHING = 0
        const val TEXT = 1
        const val LINES = 2
        const val WORDS = 3
    }
}
