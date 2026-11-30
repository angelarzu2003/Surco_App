package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.engine.recommender.ia.IaKeys
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaScorer
import dev.angel.sonora.engine.recommender.ia.IaScores
import dev.angel.sonora.engine.recommender.ia.IaSong
import java.util.concurrent.ConcurrentHashMap

/**
 * Lo que la IA le aporta al recomendador (ADR 0035): los puntajes de cada tanda de candidatas y el filtro duro de
 * música hecha con IA. Sin modelo, [scores] da null y [filter] no quita nada: todo queda igual que antes.
 */
internal class IaRanking(private val scorer: IaScorer) {

    /** Las que la base marcó como hechas con IA; se acumulan para filtrar también lo guardado de antes. */
    private val aiMade: MutableSet<TrackId> = ConcurrentHashMap.newKeySet()

    /** La última tanda se ordenó con la IA: entonces también se quitan las versiones repetidas. */
    @Volatile private var active = false

    /**
     * Puntajes de [candidates] según el historial de [model] (y [extra] al final, como la semilla de un radio). También
     * aprende cuáles son música hecha con IA, aunque no se use la IA para ordenar.
     */
    suspend fun scores(model: TasteModel, candidates: Collection<Track>, extra: Track? = null): IaScores? {
        if (candidates.isEmpty()) return null
        aiMade += scorer.aiMade(candidates)
        val history = history(model) + listOfNotNull(extra?.let { IaPlay(it, model.nowMs, it.durationMs) })
        return scorer.score(history, candidates, model.nowMs).also { active = it != null }
    }

    /** "Descubre con IA": hasta [limit] canciones del mapa cerca de tus gustos, de artistas que no escuchas. */
    suspend fun discoveries(model: TasteModel, limit: Int): List<IaSong> = scorer.discover(history(model), model.nowMs, limit)

    private fun history(model: TasteModel): List<IaPlay> = model.history.mapNotNull { event ->
        model.tracks[event.trackId]?.let { IaPlay(it, event.startedAtMs, event.durationMs) }
    }

    /** Sin las hechas con IA y, si la IA ordenó, sin dos versiones de la misma canción (artista principal + título). */
    fun filter(mix: Mix): Mix {
        val clean = if (aiMade.isEmpty()) mix.items else mix.items.filterNot { it.track.id in aiMade }
        val unique = if (active) clean.distinctBy { IaKeys.version(it.track.artist, it.track.title) } else clean
        return if (unique.size == mix.items.size) mix else mix.copy(items = unique)
    }

    companion object {
        /** Todas las canciones de las candidatas en línea de una tanda. */
        fun tracksOf(vararg lists: List<RemoteCandidate>): List<Track> =
            lists.flatMap { list -> list.map { it.track } }.distinctBy { it.id }
    }
}
