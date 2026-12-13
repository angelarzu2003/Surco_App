package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import java.util.BitSet
import kotlin.math.max

/**
 * Una escucha del historial para la IA: la canción, cuándo empezó y cuánto dura (0 = no se sabe). [row]: su fila del
 * mapa si ya se sabe (las semillas de la radio de un artista vienen del mapa y no siempre tienen video de YouTube).
 */
internal data class IaPlay(val track: Track, val startedAtMs: Long, val durationMs: Long, val row: Int? = null)

/**
 * Puntajes IA de una tanda (ya con la corrección de popularidad). Las candidatas fuera del mapa reciben la mediana,
 * calculada después de la corrección: ni se castigan ni se premian.
 */
internal class IaScores(
    val byTrack: Map<TrackId, Float>,
    /** "Por qué te la recomiendo": la canción de tu historial que más se le parece (mejora 5.1), si pasó el umbral. */
    val similarTo: Map<TrackId, Track> = emptyMap(),
    /** Datos de audio de AcousticBrainz de las candidatas que están en el mapa (mejora B). */
    val audio: Map<TrackId, IaAudio> = emptyMap(),
) {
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
        val found = found(history).takeLast(size)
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

    /** Puntaje de filas del mapa (para `prueba.json`, sin corrección de popularidad), en el mismo orden. */
    fun scoreRows(user: FloatArray, rows: List<Int>): List<Float> = songOutputs(rows).map { dot(user, it, 0, it.size) }

    /** La salida de la torre de la canción de cada fila, por lotes de `lote_canciones` (el último se rellena con ceros). */
    private fun songOutputs(rows: List<Int>): List<FloatArray> {
        val dim = manifest.inputDim
        val out = manifest.outputDim
        val batch = manifest.songBatch
        return rows.chunked(batch).flatMap { chunk ->
            val vectors = FloatArray(batch * dim)
            chunk.forEachIndexed { i, row -> map.vector(row, vectors, i * dim) }
            val songs = towers.songs(vectors)
            chunk.indices.map { i -> songs.copyOfRange(i * out, (i + 1) * out) }
        }
    }

    /**
     * Corrección de popularidad (mejora A): `alfa · log10(max(escuchas, 1))`. El modelo, tal como salió del
     * entrenamiento, se inclina hacia lo popular; con alfa 0.02 acierta más y duplica los aciertos en lo poco conocido.
     */
    private fun rarityPenalty(row: Int, alpha: Float): Float =
        if (alpha <= 0f) 0f else alpha * kotlin.math.log10(max(index.plays(row) ?: 1L, 1L).toDouble()).toFloat()

    /** Salidas de la torre de la canción de las filas de tu historial, guardadas mientras el modelo esté abierto. */
    private val historyOutputs = HashMap<Int, FloatArray>()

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
        val found = found(history)
        if (found.isEmpty()) return emptyList()
        val near = near(found.map { it.second }.distinct().takeLast(DISCOVERY_SEEDS), pool, found.mapTo(HashSet()) { it.second })
        return rank(history, nowMs, near)
    }

    /** Las escuchas que están en el mapa, con su fila. */
    private fun found(history: List<IaPlay>): List<Pair<IaPlay, Int>> =
        history.mapNotNull { play -> (play.row ?: index.row(play.track))?.let { play to it } }

    /**
     * Las [pool] filas del mapa más cerca del promedio de las direcciones de [seeds] (mejoras 5.2 y 5.3), sin las de
     * [skip]; con [only], solo entre esas filas (las de un idioma).
     */
    fun near(seeds: List<Int>, pool: Int, skip: Set<Int> = seeds.toSet(), only: BitSet? = null): List<Int> {
        if (seeds.isEmpty()) return emptyList()
        val query = FloatArray(manifest.inputDim)
        val vector = FloatArray(manifest.inputDim)
        seeds.forEach { row ->
            map.vector(row, vector)
            val norm = kotlin.math.sqrt(vector.fold(0f) { sum, v -> sum + v * v }).takeIf { it > 0f } ?: return@forEach
            for (j in vector.indices) query[j] += vector[j] / norm
        }
        return map.nearest(query, pool, skip, only)
    }

    /** [rows] ordenadas por lo que la torre del usuario calcula para [history], con la corrección de popularidad. */
    fun rank(history: List<IaPlay>, nowMs: Long, rows: List<Int>): List<Int> {
        if (rows.isEmpty()) return rows
        val user = user(history, nowMs) ?: return rows
        val scores = scoreRows(user, rows)
        return rows.indices.sortedByDescending { scores[it] - rarityPenalty(rows[it], alpha) }.map { rows[it] }
    }

    /**
     * Los idiomas que pesan en tu historial (mejora 5.4): al menos el [LANGUAGE_SHARE] de tus canciones del mapa de los
     * últimos [LANGUAGE_DAYS] días, hasta [MAX_LANGUAGES], de más a menos. null si el modelo no trae idiomas.
     */
    fun languages(history: List<IaPlay>, nowMs: Long): List<String>? {
        if (!index.hasLanguages) return null
        val since = nowMs - LANGUAGE_DAYS * DAY_MS
        val rows = found(history.filter { it.startedAtMs >= since }).map { it.second }.distinct()
        if (rows.isEmpty()) return emptyList()
        return rows.mapNotNull(index::language).groupingBy { it }.eachCount()
            .filter { it.value >= rows.size * LANGUAGE_SHARE }
            .entries.sortedByDescending { it.value }.take(MAX_LANGUAGES).map { it.key }
    }

    /**
     * Estación de un idioma (mejora 5.4): la recomendación de siempre (torre del usuario, mapa y rareza) con candidatas
     * solo de ese idioma y sin instrumentales (`voz` < [INSTRUMENTAL_VOICE]). Busca cerca de lo que escuchas en ese idioma
     * si hay suficiente; si no, cerca de todo tu historial. La torre recibe el historial normal.
     */
    fun station(code: String, history: List<IaPlay>, nowMs: Long, pool: Int): List<Int> {
        val only = index.languageRows(code) ?: return emptyList()
        val found = found(history)
        val rows = found.map { it.second }
        val inLanguage = rows.filter { only.get(it) }.distinct()
        val seeds = (if (inLanguage.size >= MIN_LANGUAGE_SEEDS) inLanguage else rows.distinct()).takeLast(DISCOVERY_SEEDS)
        // Las semillas, de todo el idioma; las candidatas, solo las que suenan (si no, la mezcla se vaciaba después).
        val near = near(seeds, pool, rows.toHashSet(), index.playableLanguageRows(code) ?: only).filterNot { row ->
            (index.audio(row)?.voice ?: VOICE_UNKNOWN) <
                INSTRUMENTAL_VOICE
        }
        return rank(history, nowMs, near)
    }

    /** El alfa de la corrección de popularidad ([IaManifest.Rarity]) para [score] y [discover]; 0 = sin corregir. */
    var alpha: Float = 0f

    /**
     * Puntaje (producto punto con [user], menos la corrección de popularidad) de cada candidata que está en el mapa.
     * Con [explainFrom] (canciones de tu historial que se pueden mostrar como motivo), cada candidata trae la más
     * parecida si pasa [SIMILAR_THRESHOLD]; si eso tarda más de [EXPLAIN_BUDGET_NS], esa tanda va sin motivos.
     */
    fun score(user: FloatArray, candidates: Collection<Track>, explainFrom: List<Track> = emptyList()): IaScores {
        val inMap = candidates.mapNotNull { track -> index.row(track)?.let { track.id to it } }.distinctBy { it.first }
        val outputs = songOutputs(inMap.map { it.second })
        val values = inMap.indices.associate { i ->
            inMap[i].first to dot(user, outputs[i], 0, outputs[i].size) - rarityPenalty(inMap[i].second, alpha)
        }
        val similar = explain(inMap.map { it.first }, outputs, explainFrom)
        val audio = inMap.mapNotNull { (id, row) -> index.audio(row)?.let { id to it } }.toMap()
        return IaScores(values, similar, audio)
    }

    /** Para cada candidata, la canción de [from] cuya salida de la torre más se le parece (coseno). */
    private fun explain(ids: List<TrackId>, outputs: List<FloatArray>, from: List<Track>): Map<TrackId, Track> {
        if (from.isEmpty() || ids.isEmpty()) return emptyMap()
        val start = System.nanoTime()
        val rows = from.mapNotNull { track -> index.row(track)?.let { track to it } }.distinctBy { it.second }.takeLast(manifest.history)
        val missing = rows.map { it.second }.filterNot(historyOutputs::containsKey)
        if (missing.isNotEmpty()) missing.zip(songOutputs(missing)).forEach { (row, out) -> historyOutputs[row] = out }
        val result = HashMap<TrackId, Track>()
        ids.forEachIndexed { i, id ->
            val best = rows.maxByOrNull { (_, row) -> cosine(outputs[i], historyOutputs.getValue(row)) } ?: return@forEachIndexed
            if (cosine(outputs[i], historyOutputs.getValue(best.second)) >= SIMILAR_THRESHOLD) result[id] = best.first
        }
        return if (System.nanoTime() - start > EXPLAIN_BUDGET_NS) emptyMap() else result
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        val norms = kotlin.math.sqrt(dot(a, a, 0, a.size) * dot(b, b, 0, b.size))
        return if (norms == 0f) 0f else dot(a, b, 0, a.size) / norms
    }

    private fun dot(user: FloatArray, songs: FloatArray, offset: Int, size: Int): Float {
        // [user] y la fila de [songs] que empieza en [offset] (se usa también con dos vectores del mismo tamaño).
        var sum = 0f
        for (j in 0 until size) sum += user[j] * songs[offset + j]
        return sum
    }

    private companion object {
        const val MS_PER_SECOND = 1_000.0

        /** Tus últimas canciones (distintas) que marcan hacia dónde buscar. */
        const val DISCOVERY_SEEDS = 15

        /** Un idioma se ofrece si es al menos el 10 % de tus canciones del mapa de los últimos 90 días (hasta 4). */
        const val LANGUAGE_SHARE = 0.1f
        const val LANGUAGE_DAYS = 90L
        const val MAX_LANGUAGES = 4
        const val DAY_MS = 24L * 60 * 60 * 1000

        /** Con al menos estas canciones tuyas en ese idioma, la estación busca cerca de ellas. */
        const val MIN_LANGUAGE_SEEDS = 3

        /** Con menos voz que esto (tabla `audio`), es instrumental: no va en una estación de idioma. */
        const val INSTRUMENTAL_VOICE = 30
        const val VOICE_UNKNOWN = 100

        /** "Por qué te la recomiendo" solo si se parece al menos esto (coseno de las salidas de la torre; ver ADR 0040). */
        const val SIMILAR_THRESHOLD = 0.5f

        /** Lo que puede tardar el motivo por tanda (5 ms): más, y esa tanda va sin motivos. */
        const val EXPLAIN_BUDGET_NS = 5_000_000L
    }
}
