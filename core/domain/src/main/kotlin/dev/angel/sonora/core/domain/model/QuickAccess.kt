package dev.angel.sonora.core.domain.model

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.random.Random

/** A dónde lleva un elemento de "Acceso rápido". */
sealed interface QuickAccessTarget {
    /** Clave estable para fijarlo ("playlist:3", "album:12", "artist:Joji", "liked"). */
    val key: String

    data class PlaylistTarget(val id: PlaylistId) : QuickAccessTarget {
        override val key get() = "playlist:${id.value}"
    }

    data class AlbumTarget(val albumId: Long) : QuickAccessTarget {
        override val key get() = "album:$albumId"
    }

    data class ArtistTarget(val name: String) : QuickAccessTarget {
        override val key get() = "artist:$name"
    }

    data object LikedTarget : QuickAccessTarget {
        override val key get() = "liked"
    }

    /** Un mix hecho de lo que más escuchas; se reproduce al tocarlo y sigue solo con música parecida. */
    data class MixTarget(val kind: QuickMixKind, val artist: String = "") : QuickAccessTarget {
        override val key get() = "mix:${kind.name.lowercase()}:$artist"
    }
}

/** Los mixes de "Acceso rápido": el nombre lo pone la pantalla según el tipo. */
enum class QuickMixKind {
    /** "Tus favoritas del mes": lo que más escuchaste últimamente. */
    FAVORITES,

    /** "Mix de <artista>": un artista que escuchas mucho. */
    ARTIST,

    /** Lo que sueles oír a esta hora (mañana, tarde o noche). */
    MORNING,
    AFTERNOON,
    NIGHT,

    /** "Redescubre": lo que escuchabas mucho y dejaste de oír. */
    REDISCOVER,
}

/**
 * Una portada de "Acceso rápido" con su nombre debajo; [subtitle] es el artista de un álbum. [tracks] son las canciones
 * de un mix ([QuickAccessTarget.MixTarget]), en orden.
 */
data class QuickAccessItem(
    val target: QuickAccessTarget,
    val title: String,
    val subtitle: String? = null,
    val artwork: List<String> = emptyList(),
    val pinned: Boolean = false,
    val tracks: List<TrackId> = emptyList(),
)

/** Una escucha con su álbum y artista (para saber qué se escucha seguido). */
data class PlayContext(
    val trackId: TrackId,
    val atMs: Long,
    val albumId: Long?,
    val album: String,
    val artist: String,
    val artworkUri: String?,
    /** 1 = la elegiste y la escuchaste; menos si la puso el autoplay; 0 si la saltaste enseguida. */
    val weight: Double = 1.0,
)

/**
 * El orden de "Acceso rápido" (ADR 0031), como en YouTube Music: primero lo fijado (en el orden en que se fijó) y luego
 * lo que más se escucha últimamente. Cada escucha pesa la mitad cada 7 días. Una lista suma las escuchas de sus
 * canciones. Si no alcanza para una página, los huecos se llenan con mixes de lo que más escuchas y, al final, con
 * las listas más recientes. Nunca sale una lista sin canciones: al entrar no había nada.
 */
object QuickAccessRanking {
    const val MAX_ITEMS = 27
    const val HALF_LIFE_MS = 7L * 24 * 60 * 60 * 1000
    private const val MIN_ITEMS = 9
    private const val MIN_ARTIST_SONGS = 2

    /** Menos que esto no vale una casilla (salía una "lista" de 2 o 3 canciones); lo fijado a mano sí se muestra. */
    const val MIN_LIST_TRACKS = 8

    /** Un álbum cuenta cuando escuchaste varias de sus canciones (no un sencillo suelto). */
    private const val MIN_ALBUM_SONGS = 3

    fun rank(sources: QuickAccessSources): List<QuickAccessItem> {
        val playlists = sources.playlists
        val pins = sources.pins
        val weights = sources.plays.filter { it.weight > 0 }
            .map { it to it.weight * 0.5.pow((sources.nowMs - it.atMs).coerceAtLeast(0).toDouble() / HALF_LIFE_MS) }
        val candidates = mutableMapOf<String, Pair<QuickAccessItem, Double>>()
        fun add(item: QuickAccessItem, score: Double) {
            val current = candidates[item.target.key]
            if (current == null || current.second < score) candidates[item.target.key] = item to score
        }
        weights.filter { (play, _) -> play.albumId != null && play.album.isNotBlank() }
            .groupBy { (play, _) -> play.albumId!! }
            .filter { (albumId, group) -> bigEnoughAlbum(albumId, group.map { it.first.trackId }, pins) }
            .forEach { (albumId, group) ->
                val newest = group.first().first
                val item =
                    QuickAccessItem(QuickAccessTarget.AlbumTarget(albumId), newest.album, newest.artist, listOfNotNull(newest.artworkUri))
                add(item, group.sumOf { it.second })
            }
        artistItems(weights, sources.hidden).forEach { (item, score) -> add(item, score) }
        playlists.filter { bigEnoughList(it, pins) }.forEach { playlist ->
            val ids = sources.playlistTracks[playlist.id].orEmpty()
            val artwork = listOfNotNull(playlist.coverUri).ifEmpty { playlist.previewArtwork }
            add(
                QuickAccessItem(QuickAccessTarget.PlaylistTarget(playlist.id), playlist.name, null, artwork),
                weights.filter {
                    it.first.trackId in
                        ids
                }.sumOf { it.second },
            )
        }
        val likedScore = weights.filter { it.first.trackId in sources.liked }.sumOf { it.second }
        if (sources.liked.size >= MIN_LIST_TRACKS ||
            QuickAccessTarget.LikedTarget.key in pins
        ) {
            add(QuickAccessItem(QuickAccessTarget.LikedTarget, ""), likedScore)
        }

        return assemble(candidates - sources.hidden, weights, sources)
    }

    /** El orden final: lo fijado, lo más escuchado (rotado si se deslizó en Inicio), mixes y listas para llenar. */
    private fun assemble(
        candidates: Map<String, Pair<QuickAccessItem, Double>>,
        weights: List<Pair<PlayContext, Double>>,
        sources: QuickAccessSources,
    ): List<QuickAccessItem> {
        val pins = sources.pins
        val playlists = sources.playlists
        val pinned = pins.mapNotNull { key -> candidates[key]?.first?.copy(pinned = true) }
        val pinnedKeys = pins.toSet()
        val rest = candidates.values.filter { it.first.target.key !in pinnedKeys }
        val used = rotate(rest.filter { it.second > 0 }.sortedByDescending { it.second }, sources.round)
        val allMixes = QuickMixes.build(weights, sources).let { mixes ->
            if (sources.round == 0) mixes else mixes.map { it.reshuffled(sources.round) }.shuffled(Random(sources.round.toLong()))
        }
        // Los huecos de la primera página: mixes hechos de lo que más escuchas (siempre tienen canciones).
        val mixes = if (pinned.size + used.size >= MIN_ITEMS) {
            emptyList()
        } else {
            allMixes.filter { it.target.key !in pinnedKeys }.take(MIN_ITEMS - pinned.size - used.size)
        }
        // Sin escuchas todavía: las listas con canciones (las más nuevas primero) para que la sección no quede vacía.
        val filler = if (pinned.size + used.size + mixes.size >= MIN_ITEMS) {
            emptyList()
        } else {
            newestLists(playlists, pinnedKeys, used).mapNotNull { candidates[it]?.first }
        }
        val pinnedMixes = pins.filter { it.startsWith(MIX_PREFIX) }
            .mapNotNull { key -> allMixes.firstOrNull { it.target.key == key }?.copy(pinned = true) }
        return (pinned + pinnedMixes + used + mixes + filler).distinctBy { it.target.key }
            .filterNot { it.target.key in sources.hidden || it.isMixOfHiddenArtist(sources.hidden) }
            .take(MAX_ITEMS)
    }

    private const val MIX_PREFIX = "mix:"

    /** Quitar a un artista también quita su "Mix de <artista>". */
    private fun QuickAccessItem.isMixOfHiddenArtist(hidden: Set<String>): Boolean {
        val mix = target as? QuickAccessTarget.MixTarget ?: return false
        return mix.kind == QuickMixKind.ARTIST && QuickAccessTarget.ArtistTarget(mix.artist).key in hidden
    }

    /** Al deslizar para actualizar, lo que más escuchas se queda arriba; el resto rota. */
    private const val FIXED_TOP = 3

    /**
     * Con [round] > 0 (se deslizó para actualizar), los [FIXED_TOP] que más escuchas se quedan y los demás salen en otro
     * orden, sorteados según cuánto los escuchas: rota sin salirse de tu gusto (solo entra lo que ya escuchas).
     */
    private fun rotate(ranked: List<Pair<QuickAccessItem, Double>>, round: Int): List<QuickAccessItem> {
        if (round == 0 || ranked.size <= FIXED_TOP) return ranked.map { it.first }
        val random = Random(round.toLong())
        val pool = ranked.drop(FIXED_TOP).toMutableList()
        val drawn = ArrayList<QuickAccessItem>(pool.size)
        while (pool.isNotEmpty()) {
            var ticket = random.nextDouble() * pool.sumOf { it.second }
            var index = 0
            while (index < pool.lastIndex && ticket > pool[index].second) {
                ticket -= pool[index].second
                index++
            }
            drawn += pool.removeAt(index).first
        }
        return ranked.take(FIXED_TOP).map { it.first } + drawn
    }

    /** Claves de las listas más recientes con canciones suficientes que todavía no salen. */
    private fun newestLists(playlists: List<Playlist>, pinned: Set<String>, used: List<QuickAccessItem>): List<String> = playlists
        .filter { it.trackCount >= MIN_LIST_TRACKS }
        .sortedByDescending { it.updatedAtMs }
        .map { QuickAccessTarget.PlaylistTarget(it.id).key }
        .filter { key -> key !in pinned && used.none { it.target.key == key } }

    /** Las mismas canciones en otro orden (y la portada acomodada distinto): el mix se siente nuevo y sigue siendo tuyo. */
    private fun QuickAccessItem.reshuffled(round: Int): QuickAccessItem {
        val random = Random(round.toLong() + target.key.hashCode())
        return copy(tracks = tracks.shuffled(random), artwork = artwork.shuffled(random))
    }

    /**
     * Un artista por persona aunque YouTube lo escriba distinto: "OllyMursVEVO", "Olly Murs" y "Olly Murs feat. Flo Rida"
     * suman juntos (antes cada nombre contaba aparte y casi ningún artista llegaba a 2 canciones). Cuenta con 2
     * canciones distintas, o con una que elegiste y oíste [MIN_REPEATS] veces. Un canal que subió un solo video y
     * sonó de pasada ("bayam400") no entra.
     */
    private fun artistItems(weights: List<Pair<PlayContext, Double>>, hidden: Set<String>): List<Pair<QuickAccessItem, Double>> {
        val hiddenArtists = hidden.filter { it.startsWith(ARTIST_PREFIX) }
            .mapTo(HashSet()) { ArtistNames.key(it.removePrefix(ARTIST_PREFIX)) }
        return weights.filter { (play, _) -> ArtistNames.key(play.artist).isNotEmpty() }
            .groupBy { (play, _) -> ArtistNames.key(play.artist) }
            .filterKeys { it !in hiddenArtists }
            // Un sello o canal ("Ryuu Music", "… Records") no es un artista: su página no tenía canciones.
            .filterValues { group -> group.none { ArtistNames.isLabel(it.first.artist) } }
            .filterValues { group ->
                group.map { it.first.trackId }.distinct().size >= MIN_ARTIST_SONGS ||
                    group.count { it.first.weight >= 1.0 } >= MIN_REPEATS
            }
            .map { (_, group) ->
                val name = ArtistNames.display(group.map { it.first.artist })
                // Varias portadas de sus canciones (la más reciente primero): si una no carga, se muestra la siguiente.
                val artwork = group.mapNotNull { it.first.artworkUri?.takeIf(String::isNotBlank) }.distinct().take(ARTIST_ARTWORK)
                QuickAccessItem(QuickAccessTarget.ArtistTarget(name), name, null, artwork) to group.sumOf { it.second }
            }
    }

    private const val ARTIST_PREFIX = "artist:"
    private const val MIN_REPEATS = 3
    private const val ARTIST_ARTWORK = 4

    private fun bigEnoughAlbum(albumId: Long, played: List<TrackId>, pins: List<String>): Boolean =
        played.distinct().size >= MIN_ALBUM_SONGS || QuickAccessTarget.AlbumTarget(albumId).key in pins

    private fun bigEnoughList(playlist: Playlist, pins: List<String>): Boolean =
        playlist.trackCount >= MIN_LIST_TRACKS || QuickAccessTarget.PlaylistTarget(playlist.id).key in pins
}

/** Los mixes que llenan "Acceso rápido": solo los que tienen suficientes canciones para sonar un rato. */
internal object QuickMixes {
    private const val MIN_TRACKS = 8
    private const val MAX_TRACKS = 25
    private const val ARTIST_MIXES = 3
    private const val MIN_ARTIST_TRACKS = 3
    private const val COLLAGE = 4
    private const val MORNING_FROM = 6
    private const val AFTERNOON_FROM = 12
    private const val NIGHT_FROM = 19
    private const val REDISCOVER_AFTER_MS = 14L * 24 * 60 * 60 * 1000

    fun build(weights: List<Pair<PlayContext, Double>>, sources: QuickAccessSources): List<QuickAccessItem> {
        if (weights.isEmpty()) return emptyList()
        val zone = sources.zone
        val now = sources.nowMs
        val bucket = bucketOf(now, zone)
        val oldOnly = weights.groupBy { it.first.trackId }
            .filterValues { group -> group.all { now - it.first.atMs > REDISCOVER_AFTER_MS } }
            .values.flatten()
        val artists = weights.filter { it.first.artist.isNotBlank() }
            .groupBy { it.first.artist }
            .filterValues { group -> group.map { it.first.trackId }.distinct().size >= MIN_ARTIST_TRACKS }
            .entries.sortedByDescending { (_, group) -> group.sumOf { it.second } }
            .take(ARTIST_MIXES)
        return listOfNotNull(
            mix(QuickAccessTarget.MixTarget(QuickMixKind.FAVORITES), weights),
            mix(QuickAccessTarget.MixTarget(bucket), weights.filter { bucketOf(it.first.atMs, zone) == bucket }),
        ) + artists.mapNotNull { (artist, group) -> mix(QuickAccessTarget.MixTarget(QuickMixKind.ARTIST, artist), group) } +
            listOfNotNull(mix(QuickAccessTarget.MixTarget(QuickMixKind.REDISCOVER), oldOnly))
    }

    /** Las canciones que más pesan, una vez cada una; con menos de [MIN_TRACKS] no vale la pena. */
    private fun mix(target: QuickAccessTarget.MixTarget, plays: List<Pair<PlayContext, Double>>): QuickAccessItem? {
        val ranked = plays.groupBy { it.first.trackId }
            .entries.sortedByDescending { (_, group) -> group.sumOf { it.second } }
            .take(MAX_TRACKS)
        if (ranked.size < MIN_TRACKS) return null
        val artwork = ranked.mapNotNull { (_, group) -> group.first().first.artworkUri }.distinct().take(COLLAGE)
        return QuickAccessItem(target, title = target.artist, artwork = artwork, tracks = ranked.map { it.key })
    }

    private fun bucketOf(atMs: Long, zone: ZoneId): QuickMixKind = when (Instant.ofEpochMilli(atMs).atZone(zone).hour) {
        in MORNING_FROM until AFTERNOON_FROM -> QuickMixKind.MORNING
        in AFTERNOON_FROM until NIGHT_FROM -> QuickMixKind.AFTERNOON
        else -> QuickMixKind.NIGHT
    }
}

/** Lo que se necesita para ordenar "Acceso rápido"; [pins] son claves en el orden en que se fijaron. */
data class QuickAccessSources(
    val plays: List<PlayContext>,
    val playlists: List<Playlist>,
    val playlistTracks: Map<PlaylistId, Set<TrackId>>,
    val liked: Set<TrackId>,
    val pins: List<String>,
    val nowMs: Long,
    /** Para saber qué es "de noche" o "de mañana" para ti. */
    val zone: ZoneId = ZoneId.systemDefault(),
    /** Veces que se deslizó para actualizar Inicio: cambia la selección sin salirse de tu gusto. */
    val round: Int = 0,
    /** Claves que el usuario quitó ("Quitar de Acceso rápido"). */
    val hidden: Set<String> = emptySet(),
)

/** Nombres de artista como los escribe YouTube ("OllyMursVEVO", "Bad Bunny - Topic", "Olly Murs ft. Flo Rida"). */
internal object ArtistNames {
    private val MARKS = Regex("\\p{Mn}+")
    private val FEATURING = Regex("\\s*\\(?\\b(feat|ft|featuring)\\b\\.?.*$", RegexOption.IGNORE_CASE)
    private val CHANNEL_SUFFIX = Regex("(\\s*-\\s*topic|\\s*-\\s*tema|vevo|\\s*official|\\s*oficial)$", RegexOption.IGNORE_CASE)
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** Sellos y canales que suben música de otros: "Ryuu Music", "Spinnin' Records", "Lyrics Vault". */
    private val LABEL = Regex("\\b(music|musica|records|recordings|entertainment|lyrics|letras|vibes|nation)$", RegexOption.IGNORE_CASE)

    fun isLabel(artist: String): Boolean = LABEL.containsMatchIn(main(artist))

    /** El artista principal, sin invitados ni el sufijo del canal. */
    private fun main(artist: String): String = CHANNEL_SUFFIX.replace(FEATURING.replace(artist.trim(), ""), "").trim()

    /** Clave para comparar: sin mayúsculas, acentos, espacios ni signos ("ollymurs"). */
    fun key(artist: String): String =
        NOT_WORD.replace(MARKS.replace(Normalizer.normalize(main(artist).lowercase(), Normalizer.Form.NFD), ""), "")

    /** El nombre que se muestra: el que más aparece escrito como persona ("Olly Murs"), no como canal. */
    fun display(names: List<String>): String {
        val clean = names.filter { main(it) == it.trim() }
        return (clean.ifEmpty { names }).groupingBy { main(it) }.eachCount().maxBy { it.value }.key
    }
}
