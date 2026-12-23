package dev.angel.sonora.core.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Un mes (1–12) o, con [month] null, el año completo. */
data class RecapPeriod(val year: Int, val month: Int? = null) {
    val isYear: Boolean get() = month == null

    /** Inicio (incluido) y fin (excluido) en milisegundos, en la zona horaria del teléfono. */
    fun range(zone: ZoneId): LongRange {
        val start = LocalDate.of(year, month ?: 1, 1)
        val end = if (month == null) start.plusYears(1) else start.plusMonths(1)
        return start.atStartOfDay(zone).toInstant().toEpochMilli() until end.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    companion object {
        fun of(epochMs: Long, zone: ZoneId): RecapPeriod {
            val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            return RecapPeriod(date.year, date.monthValue)
        }
    }
}

data class RecapCount(val name: String, val plays: Int, val minutes: Long)

data class RecapTrack(val track: Track, val plays: Int, val minutes: Long)

/** Resumen de escucha (plan, extras: "Resumen anual y mensual", Fase 6). */
data class Recap(
    val period: RecapPeriod,
    val minutes: Long,
    val plays: Int,
    val distinctTracks: Int,
    val distinctArtists: Int,
    val topArtists: List<RecapCount>,
    val topTracks: List<RecapTrack>,
    val topGenres: List<RecapCount>,
    /** Promedio de las canciones analizadas, ponderado por tiempo escuchado. */
    val averageBpm: Float?,
    /** Hora local (0–23) con más tiempo escuchado. */
    val favoriteHour: Int?,
    /** "Descubrimiento": la que más sonó entre las que escuchaste por primera vez en el periodo. */
    val discovery: RecapTrack?,
    /** Canciones que sonaron por primera vez en el periodo. */
    val newTracks: Int,
    /** Mes (1–12) con más tiempo escuchado. */
    val favoriteMonth: Int? = null,
    /** Más días seguidos con al menos una escucha. */
    val longestStreakDays: Int = 0,
    /** La canción que más sonó del primero de [topArtists]: puede no estar en [topTracks]. */
    val topArtistTrack: Track? = null,
) {
    val isEmpty: Boolean get() = plays == 0
}

/** Una escucha con lo que el resumen necesita de su canción. */
data class RecapEvent(
    val trackId: Long,
    val startedAtMs: Long,
    val listenedMs: Long,
    val fraction: Float,
    val artist: String,
    val genre: String?,
    val bpm: Float?,
    /** Lo que dura la canción (0 = no se sabe). */
    val durationMs: Long = 0,
    /** Vino de otra app (historial de YouTube Music): sonó, pero no se sabe cuánto. */
    val imported: Boolean = false,
)

/** Totales de un periodo con las canciones como ids; el repositorio las cambia por [Track]. */
data class RecapStats(
    val minutes: Long,
    val plays: Int,
    val distinctTracks: Int,
    val distinctArtists: Int,
    val topArtists: List<RecapCount>,
    val topTracks: List<Pair<Long, RecapCount>>,
    val topGenres: List<RecapCount>,
    val averageBpm: Float?,
    val favoriteHour: Int?,
    val discovery: Pair<Long, RecapCount>?,
    val newTracks: Int,
    val favoriteMonth: Int? = null,
    val longestStreakDays: Int = 0,
    val topArtistTrack: Long? = null,
)

/**
 * Cálculo del resumen sobre las escuchas de `play_events`. Una escucha cuenta como reproducción con 30 s o la mitad
 * de la canción (lo de menos se saltó enseguida); los minutos suman lo que de verdad sonó ([listenedMs]): solo música
 * del reproductor (los videos no se anotan), nunca más que lo que dura la canción y sin lo importado de otras apps.
 */
object RecapCalculator {
    const val TOP = 5
    private const val MIN_PLAY_MS = 30_000L
    private const val MIN_PLAY_FRACTION = 0.5f
    private const val MS_PER_MINUTE = 60_000L

    /** Una etiqueta puede traer varios géneros ("Rock; Pop"); la barra no separa ("Hip-Hop/Rap" es uno). */
    private val GENRE_SEPARATORS = Regex("[;,]")

    /** Lo que se considera una escucha larga sin saber cuánto dura la canción. */
    private const val MAX_UNKNOWN_MS = 30 * MS_PER_MINUTE

    /**
     * Lo que de verdad sonó de una escucha (pedido del dueño, 10/12: "minutos 100 % fieles"). El reproductor mide el
     * tiempo que suena, pero si se quedaba "sonando" sin avanzar (un stream trabado con la pantalla apagada) una escucha
     * podía sumar más que la canción entera. Las importadas de YouTube Music no tienen tiempo real: 0.
     */
    fun listenedMs(event: RecapEvent): Long = when {
        event.imported -> 0L
        event.durationMs > 0 -> minOf(event.listenedMs, event.durationMs)
        else -> minOf(event.listenedMs, MAX_UNKNOWN_MS)
    }.coerceAtLeast(0L)

    fun counts(event: RecapEvent): Boolean = listenedMs(event) >= MIN_PLAY_MS || event.fraction >= MIN_PLAY_FRACTION

    /** @param firstPlays primera escucha de cada canción en todo el historial (para los descubrimientos). */
    fun compute(events: List<RecapEvent>, firstPlays: Map<Long, Long>, range: LongRange, zone: ZoneId): RecapStats {
        val inRange = events.filter { it.startedAtMs in range }
        val played = inRange.filter(::counts)
        val byTrack = played.groupBy { it.trackId }.mapValues { (_, list) -> tally(list) }
        val newIds = byTrack.keys.filter { id -> firstPlays[id]?.let { it in range } == true }
        val artists = played.filter { it.artist.isNotBlank() }.groupBy { it.artist.trim() }
        val topArtists = artists.map { (name, list) -> tally(list).copy(name = name) }.sortedWith(RANKING).take(TOP)
        return RecapStats(
            minutes = inRange.sumOf { listenedMs(it) } / MS_PER_MINUTE,
            plays = played.size,
            distinctTracks = byTrack.size,
            distinctArtists = artists.size,
            topArtists = topArtists,
            topArtistTrack = topArtists.firstOrNull()?.let { mostPlayed(artists.getValue(it.name)) },
            topTracks = byTrack.entries.sortedWith(compareBy(RANKING) { it.value }).take(TOP).map { it.key to it.value },
            topGenres = genres(played),
            averageBpm = averageBpm(inRange),
            favoriteHour = favorite(inRange) { Instant.ofEpochMilli(it.startedAtMs).atZone(zone).hour },
            discovery = newIds.map { it to byTrack.getValue(it) }.sortedWith(compareBy(RANKING) { it.second }).firstOrNull(),
            newTracks = newIds.size,
            favoriteMonth = favorite(inRange) { Instant.ofEpochMilli(it.startedAtMs).atZone(zone).monthValue },
            longestStreakDays = longestStreak(played.map { Instant.ofEpochMilli(it.startedAtMs).atZone(zone).toLocalDate() }),
        )
    }

    /** La hora o el mes con más tiempo; a igualdad (todo importado: sin tiempo), con más escuchas. Antes salía cualquiera. */
    private fun favorite(events: List<RecapEvent>, part: (RecapEvent) -> Int): Int? = events.groupBy(part).entries
        .maxWithOrNull(compareBy({ (_, list) -> list.sumOf { listenedMs(it) } }, { (_, list) -> list.count(::counts) }))?.key

    private fun mostPlayed(list: List<RecapEvent>): Long =
        list.groupBy { it.trackId }.minWith(compareBy(RANKING) { (_, plays) -> tally(plays) }).key

    /** Más días seguidos (en el calendario del teléfono) entre [days]. */
    fun longestStreak(days: List<LocalDate>): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (day in days.toSortedSet()) {
            run = if (previous?.plusDays(1) == day) run + 1 else 1
            best = maxOf(best, run)
            previous = day
        }
        return best
    }

    private fun tally(list: List<RecapEvent>) = RecapCount("", list.size, list.sumOf { listenedMs(it) } / MS_PER_MINUTE)

    private fun genres(played: List<RecapEvent>): List<RecapCount> = played
        .flatMap { event -> event.genre.orEmpty().split(GENRE_SEPARATORS).map { it.trim() to event } }
        .filter { (genre, _) -> genre.isNotEmpty() }
        // Mismo género escrito distinto ("rock" y "Rock"): se agrupa y se muestra como aparece más.
        .groupBy({ (genre, _) -> genre.lowercase() }, { it })
        .map { (_, pairs) ->
            val name = pairs.groupingBy { it.first }.eachCount().maxBy { it.value }.key
            tally(pairs.map { it.second }).copy(name = name)
        }
        .sortedWith(RANKING)
        .take(TOP)

    private fun averageBpm(events: List<RecapEvent>): Float? {
        val analyzed = events.filter { (it.bpm ?: 0f) > 0f && listenedMs(it) > 0 }
        val weight = analyzed.sumOf { listenedMs(it) }
        if (weight == 0L) return null
        return (analyzed.sumOf { (it.bpm ?: 0f).toDouble() * listenedMs(it) } / weight).toFloat()
    }

    /** Más reproducciones primero; a igualdad, más minutos; luego por nombre para que el orden sea estable. */
    private val RANKING = compareByDescending<RecapCount> { it.plays }.thenByDescending { it.minutes }.thenBy { it.name }
}
