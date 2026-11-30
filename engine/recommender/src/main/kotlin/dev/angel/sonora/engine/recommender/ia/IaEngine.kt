package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import kotlin.math.max

/** Una escucha del historial para la IA: la canción, cuándo empezó y cuánto dura (0 = no se sabe). */
internal data class IaPlay(val track: Track, val startedAtMs: Long, val durationMs: Long)

/** Puntajes IA de una tanda. Las candidatas fuera del mapa reciben la mediana: ni se castigan ni se premian. */
internal class IaScores(val byTrack: Map<TrackId, Float>) {
    val median: Float = byTrack.values.sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }

    fun of(id: TrackId): Float = byTrack[id] ?: median
}

/**
 * El cálculo de la IA (ADR 0035), igual que en la PC: historial (las últimas canciones que están en el mapa, de la más
 * vieja a la más nueva, con sus escalones de tiempo), torre del usuario, torre de cada candidata por lotes y producto
 * punto. Sin el reloj ni Android: se prueba en la PC.
 */
internal class IaEngine(
    private val map: SongMap,
    private val index: SongIndex,
    private val towers: IaTowers,
    private val manifest: IaManifest,
) {
    /** El vector del usuario (`usuario[k-1]`); null si ninguna escucha está en el mapa (k = 0: sin IA). */
    fun user(history: List<IaPlay>, nowMs: Long): FloatArray? {
        val size = manifest.history
        val found = history.mapNotNull { play -> index.row(play.track)?.let { play to it } }.takeLast(size)
        if (found.isEmpty()) return null
        return userFromRows(found.map { it.second }, found.indices.map { step(found, it, nowMs) })
    }

    /** Lo mismo desde filas del mapa y escalones ya calculados (así vienen los casos de `prueba.json`). */
    fun userFromRows(rows: List<Int>, steps: List<Int>): FloatArray? {
        if (rows.isEmpty()) return null
        val dim = manifest.inputDim
        val stepCount = manifest.timeSteps
        val vectors = FloatArray(manifest.history * dim)
        val time = FloatArray(manifest.history * stepCount)
        val lastSteps = steps.takeLast(manifest.history)
        rows.takeLast(manifest.history).forEachIndexed { i, row ->
            map.vector(row, vectors, i * dim)
            time[i * stepCount + lastSteps[i].coerceIn(0, stepCount - 1)] = 1f
        }
        val out = towers.user(vectors, time)
        val last = minOf(rows.size, manifest.history) - 1
        return out.copyOfRange(last * manifest.outputDim, (last + 1) * manifest.outputDim)
    }

    /** Puntaje de filas del mapa (para `prueba.json`), en el mismo orden. */
    fun scoreRows(user: FloatArray, rows: List<Int>): List<Float> {
        val dim = manifest.inputDim
        val out = manifest.outputDim
        val batch = manifest.songBatch
        return rows.chunked(batch).flatMap { chunk ->
            val vectors = FloatArray(batch * dim)
            chunk.forEachIndexed { i, row -> map.vector(row, vectors, i * dim) }
            val songs = towers.songs(vectors)
            chunk.indices.map { i -> dot(user, songs, i * out, out) }
        }
    }

    /** Escalón de la escucha [i]: hasta el inicio de la siguiente; la última, hasta ahora (o lo que dura, si es más). */
    private fun step(found: List<Pair<IaPlay, Int>>, i: Int, nowMs: Long): Int {
        val play = found[i].first
        if (i < found.size - 1) return IaKeys.timeStep((found[i + 1].first.startedAtMs - play.startedAtMs) / MS_PER_SECOND)
        if (play.durationMs <= 0) return IaKeys.UNKNOWN_STEP
        return IaKeys.timeStep(max(nowMs - play.startedAtMs, play.durationMs) / MS_PER_SECOND)
    }

    /**
     * "Descubre con IA": las filas del mapa más cercanas a tus últimas canciones (el promedio de sus direcciones), sin
     * las que ya escuchaste, ordenadas por lo que la torre del usuario calcula para ti. Vacío si nada de tu historial
     * está en el mapa.
     */
    fun discover(history: List<IaPlay>, nowMs: Long, pool: Int): List<Int> {
        val found = history.mapNotNull { play -> index.row(play.track)?.let { play to it } }
        if (found.isEmpty()) return emptyList()
        val seeds = found.map { it.second }.distinct().takeLast(DISCOVERY_SEEDS)
        val query = FloatArray(manifest.inputDim)
        val vector = FloatArray(manifest.inputDim)
        seeds.forEach { row ->
            map.vector(row, vector)
            val norm = kotlin.math.sqrt(vector.fold(0f) { sum, v -> sum + v * v }).takeIf { it > 0f } ?: return@forEach
            for (j in vector.indices) query[j] += vector[j] / norm
        }
        val near = map.nearest(query, pool, found.mapTo(HashSet()) { it.second })
        val user = user(history, nowMs) ?: return near
        val scores = scoreRows(user, near)
        return near.indices.sortedByDescending { scores[it] }.map { near[it] }
    }

    /** Puntaje (producto punto con [user]) de cada candidata que está en el mapa. */
    fun score(user: FloatArray, candidates: Collection<Track>): IaScores {
        val inMap = candidates.mapNotNull { track -> index.row(track)?.let { track.id to it } }.distinctBy { it.first }
        // Por lotes de `lote_canciones`; el último se rellena con ceros y esas filas se descartan.
        val values = scoreRows(user, inMap.map { it.second })
        return IaScores(inMap.indices.associate { inMap[it].first to values[it] })
    }

    private fun dot(user: FloatArray, songs: FloatArray, offset: Int, size: Int): Float {
        var sum = 0f
        for (j in 0 until size) sum += user[j] * songs[offset + j]
        return sum
    }

    private companion object {
        const val MS_PER_SECOND = 1_000.0

        /** Tus últimas canciones (distintas) que marcan hacia dónde buscar. */
        const val DISCOVERY_SEEDS = 15
    }
}
