package dev.angel.sonora.engine.streaming.lyrics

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
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.first

/**
 * La letra del archivo y, si no trae, la de las fuentes en línea en el orden de Ajustes. Gana la primera sincronizada;
 * una de solo texto se usa si ninguna otra la trae con tiempos. Se guarda en Room para verla sin red; si no hay letra se
 * recuerda un día para no preguntar cada vez que suena (antes, una semana: una letra recién subida tardaba en aparecer).
 * "Buscar de nuevo" ([refresh]) pregunta en ese momento.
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
        if (cached?.found == true) return cached.toLyrics()
        val askOnline = force || cached == null || clock.nowMs() - cached.fetchedAtMs > RETRY_MISSING.inWholeMilliseconds

        // Primero la letra que trae el propio archivo: funciona sin red, es la que eligió quien lo etiquetó y se
        // vuelve a mirar aunque antes no hubiera letra (leerla es local y el archivo pudo re-etiquetarse).
        val entry = fromFile(track) ?: if (askOnline && network.canStream.value) fromOnline(track) else null
        return (entry ?: cached)?.toLyrics()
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
        var best: CachedLyrics? = null
        var someFailed = false
        val order = settings.settings.first().lyricsSources.mapNotNull(providers::get)
        for (provider in order) {
            val entry = try {
                provider.find(track)?.let { found ->
                    CachedLyrics(found.syncedLrc, found.plain, found.instrumental, found = true, clock.nowMs(), provider.source)
                }
            } catch (_: IOException) {
                someFailed = true
                null
            }
            if (entry != null && (best == null || entry.isFinal())) best = entry
            if (best?.isFinal() == true) break
        }
        val missing = CachedLyrics(null, null, instrumental = false, found = false, fetchedAtMs = clock.nowMs())
        return (best ?: missing.takeUnless { someFailed || order.isEmpty() })?.also { cache.put(track.id, it) }
    }

    /** Ya no hay nada mejor que buscar en las demás fuentes. */
    private fun CachedLyrics.isFinal(): Boolean = instrumental || !syncedLrc.isNullOrBlank()

    private fun CachedLyrics.toLyrics(): Lyrics? {
        if (!found) return null
        return Lyrics(synced = syncedLrc?.let(LrcParser::parse).orEmpty(), plain = plain, instrumental = instrumental, source = source)
    }

    private companion object {
        val RETRY_MISSING = 1.days
    }
}
