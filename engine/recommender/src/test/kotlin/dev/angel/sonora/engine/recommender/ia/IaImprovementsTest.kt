package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.config.RankWeights
import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.IaRarity
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.recommender.IaStations
import dev.angel.sonora.engine.recommender.MixBuilder
import dev.angel.sonora.engine.recommender.RemoteCandidate
import dev.angel.sonora.engine.recommender.SessionReaction
import dev.angel.sonora.engine.recommender.TasteModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.BitSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mapa de 4 canciones de 2 números: [1,0], [0,1], [1,1], [-1,0]; torres que devuelven lo que reciben. */
private object Toy {
    val manifest = IaManifest(
        format = 1,
        version = "prueba",
        history = 3,
        inputDim = 2,
        outputDim = 2,
        timeSteps = 64,
        songBatch = 2,
        files = emptyMap(),
        models = emptyMap(),
    )

    fun map() = SongMap(
        ByteBuffer.allocate(8 + 12 + 4 * 4 + 8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("SURCOIA1".toByteArray()).putInt(1).putInt(4).putInt(2)
            repeat(4) { putFloat(1f) }
            put(byteArrayOf(1, 0, 0, 1, 1, 1, -1, 0))
        },
    )

    object Towers : IaTowers {
        override fun user(history: FloatArray, time: FloatArray): FloatArray = history

        override fun songs(vectors: FloatArray): FloatArray = vectors

        override fun close() = Unit
    }

    class Index(
        private val plays: Map<Int, Long> = emptyMap(),
        private val audio: Map<Int, IaAudio> = emptyMap(),
        private val languages: Map<Int, String>? = null,
        private val playable: Set<Int>? = null,
    ) : SongIndex {
        override val hasLanguages: Boolean get() = languages != null

        override fun language(row: Int): String? = languages?.get(row)

        override fun languageRows(code: String): BitSet? =
            languages?.let { all -> BitSet().apply { all.filterValues { it == code }.keys.forEach(::set) } }

        override fun playableLanguageRows(code: String): BitSet? =
            languageRows(code)?.apply { playable?.let { keep -> (0 until length()).filterNot(keep::contains).forEach(::clear) } }

        override fun languages(): List<String>? = languages?.values?.distinct()

        override fun row(track: Track): Int? = (track.id.value - 1).toInt().takeIf { it in 0..3 }

        override fun aiMade(row: Int): Boolean = false

        override fun song(row: Int): IaSong? = null

        override val aiArtists: Set<String> = emptySet()

        override fun plays(row: Int): Long? = plays[row]

        override fun audio(row: Int): IaAudio? = audio[row]

        override fun close() = Unit
    }

    fun audio(bpm: Float, key: Int = 0, party: Int = 50, relaxed: Int = 50, acoustic: Int = 50, aggressive: Int = 50) =
        IaAudio(bpm, key, true, 50, 50, 50, relaxed, aggressive, party, acoustic, 50, 50, 50)

    fun model(tracks: List<Track>, history: List<PlayEvent> = emptyList(), nowMs: Long = 0) = TasteModel(
        candidates = tracks,
        tracks = tracks.associateBy { it.id },
        features = emptyMap(),
        positions = emptyMap(),
        space = null,
        weights = emptyMap(),
        artistWeights = emptyMap(),
        genreWeights = emptyMap(),
        disliked = emptySet(),
        lastPlayed = emptyMap(),
        playCounts = emptyMap(),
        clusters = emptyList(),
        session = null,
        recentLikes = emptyList(),
        seeds = emptyList(),
        nowMs = nowMs,
        history = history,
    )
}

/** Mejora A: corrección de popularidad. */
class IaRarityTest {
    // Fila 0 es un éxito (un millón de escuchas), la 1 tiene 10 y la 2 casi nadie la oyó.
    private val engine = IaEngine(Toy.map(), Toy.Index(plays = mapOf(0 to 1_000_000L, 1 to 10L, 2 to 1L)), Toy.Towers, Toy.manifest)
    private val user = floatArrayOf(1f, 1f)
    private val tracks = listOf(testTrack(1), testTrack(2), testTrack(3))

    @Test
    fun `without rarity the order is the same as before`() {
        engine.alpha = 0f
        val scores = engine.score(user, tracks)
        assertEquals(1f, scores.of(TrackId(1)), 1e-6f)
        assertEquals(1f, scores.of(TrackId(2)), 1e-6f)
        assertEquals(2f, scores.of(TrackId(3)), 1e-6f)
    }

    @Test
    fun `with rarity the popular ones go down and the median is taken after`() {
        engine.alpha = 0.02f
        val scores = engine.score(user, tracks)
        // 1 − 0.02 · log10(1 000 000) = 0.88; 1 − 0.02 · log10(10) = 0.98; log10(1) = 0.
        assertEquals(0.88f, scores.of(TrackId(1)), 1e-5f)
        assertEquals(0.98f, scores.of(TrackId(2)), 1e-5f)
        assertEquals(2f, scores.of(TrackId(3)), 1e-5f)
        // Una fuera del mapa recibe la mediana ya corregida.
        assertEquals(0.98f, scores.of(TrackId(99)), 1e-5f)
    }

    @Test
    fun `a manifest without rarity uses the measured values and nothing over the limit is used`() {
        val base = """{"formato": 1, "version": "v", "tamanos": {"historial": 50, "dim_entrada": 128, "dim_salida": 256,
            "escalones_tiempo": 64, "lote_canciones": 500}"""
        val old = IaManifest.parse("$base}")!!.rarity
        assertEquals(0.02f, old.alpha(IaRarity.NORMAL), 0f)
        assertEquals(0.04f, old.alpha(IaRarity.MORE_UNKNOWN), 0f)
        assertEquals(0f, old.alpha(IaRarity.OFF), 0f)
        val new = IaManifest.parse("""$base, "rareza": {"normal": 0.03, "mas_desconocidas": 0.5}}""")!!.rarity
        assertEquals(0.03f, new.alpha(IaRarity.NORMAL), 0f)
        assertEquals(IaManifest.MAX_RARITY, new.alpha(IaRarity.MORE_UNKNOWN), 0f)
    }
}

/** Mejora 5.1: "Por qué te la recomiendo". */
class IaExplainTest {
    private val engine = IaEngine(Toy.map(), Toy.Index(), Toy.Towers, Toy.manifest)

    @Test
    fun `the most similar song of the history is the reason, only over the threshold`() {
        val history = listOf(testTrack(1, title = "A"), testTrack(2, title = "B"))
        val scores = engine.score(floatArrayOf(1f, 0f), listOf(testTrack(3), testTrack(4)), explainFrom = history)
        // [1,1] se parece igual a [1,0] y a [0,1] (0.71, pasa); [-1,0] no se parece a nada (no pasa).
        assertEquals("A", scores.similarTo[TrackId(3)]?.title)
        assertTrue(TrackId(4) !in scores.similarTo)
    }

    @Test
    fun `a generic reason becomes the similar song and a specific one stays`() {
        val like = testTrack(1, title = "Tu canción", artist = "Tu artista")
        val candidate = testTrack(3)
        val model = Toy.model(listOf(candidate))
        val scores = IaScores(mapOf(candidate.id to 1f), similarTo = mapOf(candidate.id to like))
        val builder = MixBuilder(model, RankWeights(0.4f, 0.3f, 0.1f, 0.2f, ia = 0.3f), RecommenderConfig(), ia = scores)
        val popular = builder.scoreRemote(RemoteCandidate(candidate, 1f, RecommendationReason.Popular))
        assertEquals(RecommendationReason.SimilarTo("Tu canción", "Tu artista"), popular.reason)
        val byArtist = builder.scoreRemote(RemoteCandidate(candidate, 1f, RecommendationReason.Artist("X")))
        assertEquals(RecommendationReason.Artist("X"), byArtist.reason)
    }
}

/** Mejora C: reaccionar a la sesión. */
class SessionReactionTest {
    private val hour = SessionReaction.GAP_MS
    private val a1 = testTrack(1, artist = "Bad Bunny")
    private val a2 = testTrack(2, artist = "Bad Bunny, Jhay Cortez")
    private val b1 = testTrack(3, artist = "Karol G")
    private val b2 = testTrack(4, artist = "Karol G")
    private val tracks = listOf(a1, a2, b1, b2).associateBy { it.id }

    private fun play(track: Track, at: Long, listened: Long, end: PlayEndReason) =
        PlayEvent(track.id, at, listened, 200_000, end, PlayOrigin.MANUAL, AudioOutput.SPEAKER)

    @Test
    fun `two early skips of the same main artist push it down, one does not`() {
        val now = 10 * hour
        val one = SessionReaction.of(listOf(play(a1, now - 60_000, 5_000, PlayEndReason.SKIPPED)), tracks, now)
        assertEquals(0f, one.adjust("Bad Bunny"), 0f)
        val two = SessionReaction.of(
            listOf(play(a1, now - 120_000, 5_000, PlayEndReason.SKIPPED), play(a2, now - 60_000, 10_000, PlayEndReason.SKIPPED)),
            tracks,
            now,
        )
        assertEquals(-SessionReaction.DOWN, two.adjust("Bad Bunny feat. Otro"), 0f)
        assertEquals(0f, two.adjust("Karol G"), 0f)
    }

    @Test
    fun `the session starts over after an hour without playing`() {
        val now = 10 * hour
        val events =
            listOf(play(a1, now - 3 * hour, 5_000, PlayEndReason.SKIPPED), play(a2, now - 3 * hour + 60_000, 5_000, PlayEndReason.SKIPPED))
        assertTrue(SessionReaction.of(events, tracks, now).isEmpty)
    }

    @Test
    fun `two finished songs in a row of an artist push it up a little`() {
        val now = 10 * hour
        val events = listOf(
            play(b1, now - 500_000, 200_000, PlayEndReason.COMPLETED),
            play(b2, now - 250_000, 200_000, PlayEndReason.COMPLETED),
        )
        assertEquals(SessionReaction.UP, SessionReaction.of(events, tracks, now).adjust("Karol G"), 0f)
    }
}

/** Mejora B: datos de audio de AcousticBrainz. */
class IaAudioTest {
    @Test
    fun `moods follow the catalog probabilities`() {
        val party = Toy.audio(128f, party = 95, relaxed = 5, acoustic = 5, aggressive = 70)
        val calm = Toy.audio(80f, party = 5, relaxed = 95, acoustic = 90, aggressive = 5)
        assertTrue(IaAudioFit.mood(Mood.ENERGY, party) > IaAudioFit.mood(Mood.ENERGY, calm))
        assertTrue(IaAudioFit.mood(Mood.CHILL, calm) > IaAudioFit.mood(Mood.CHILL, party))
    }

    @Test
    fun `a radio orders unanalyzed songs by catalog tempo and key, own analysis wins`() {
        val seed = testTrack(1, title = "Semilla")
        val far = testTrack(2, title = "Lejos", artist = "Otro")
        val near = testTrack(3, title = "Cerca", artist = "Otro más")
        val model = Toy.model(listOf(seed, far, near))
        val remote =
            listOf(RemoteCandidate(far, 1f, RecommendationReason.Popular), RemoteCandidate(near, 0.2f, RecommendationReason.Popular))
        val weights = RankWeights(0.4f, 0.3f, 0.1f, 0.2f)
        val plain = MixBuilder(model, weights, RecommenderConfig(), externalOnly = true).radio(seed, remote)
        assertEquals(listOf("Semilla", "Lejos", "Cerca"), plain.items.map { it.track.title })
        val audio = mapOf(seed.id to Toy.audio(120f, key = 0), far.id to Toy.audio(80f, key = 6), near.id to Toy.audio(121f, key = 0))
        val withCatalog = MixBuilder(model, weights, RecommenderConfig(), externalOnly = true, ia = IaScores(emptyMap(), audio = audio))
            .radio(seed, remote)
        assertEquals(listOf("Semilla", "Cerca", "Lejos"), withCatalog.items.map { it.track.title })
    }
}

/** Mejoras 5.2–5.4: vecinas del mapa, radio de artista, "Sugerir canciones" y estaciones por idioma. */
class IaStationsTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 200 * day

    private fun play(id: Long, at: Long) = IaPlay(testTrack(id), at, 0)

    @Test
    fun `the neighbours of some seeds never include the seeds and respect a row filter`() {
        val engine = IaEngine(Toy.map(), Toy.Index(), Toy.Towers, Toy.manifest)
        // [1,0]: lo más cerca es [1,1]; [0,1] queda en ángulo recto y [-1,0] al revés.
        assertEquals(listOf(2, 1, 3), engine.near(listOf(0), 4))
        assertEquals(listOf(1), engine.near(listOf(0), 4, only = BitSet().apply { set(1) }))
    }

    @Test
    fun `a station only brings songs of its language, never instrumentals nor what you already heard`() {
        val instrumental = IaAudio(120f, 0, true, 50, 50, 50, 50, 50, 50, 50, 50, voice = 10, bright = 50)
        val index = Toy.Index(audio = mapOf(1 to instrumental), languages = mapOf(0 to "jpn", 1 to "jpn", 2 to "jpn", 3 to "spa"))
        val engine = IaEngine(Toy.map(), index, Toy.Towers, Toy.manifest)
        // Escuchaste la fila 0 (japonés): queda la 2; la 1 es instrumental y la 3 es en español.
        assertEquals(listOf(2), engine.station("jpn", listOf(play(1, now - day)), now, 10))
    }

    @Test
    fun `a station only brings songs that play without searching, but its seeds are all of the language`() {
        val index = Toy.Index(languages = mapOf(0 to "jpn", 1 to "jpn", 2 to "jpn", 3 to "spa"), playable = setOf(1))
        val engine = IaEngine(Toy.map(), index, Toy.Towers, Toy.manifest)
        // La fila 0 que escuchaste no tiene video pero cuenta como japonés; la 2 tampoco tiene: solo queda la 1.
        assertEquals(listOf(1), engine.station("jpn", listOf(play(1, now - day)), now, 10))
    }

    @Test
    fun `the offered languages come from the last 90 days of history, and without the table there are none`() {
        val index = Toy.Index(languages = mapOf(0 to "spa", 1 to "jpn", 2 to "jpn", 3 to "fra"))
        val engine = IaEngine(Toy.map(), index, Toy.Towers, Toy.manifest)
        val history = listOf(play(4, now - 100 * day), play(1, now - 3 * day), play(2, now - 2 * day), play(3, now - day))
        assertEquals(listOf("jpn", "spa"), engine.languages(history, now))
        assertEquals(null, IaEngine(Toy.map(), Toy.Index(), Toy.Towers, Toy.manifest).languages(history, now))
        assertTrue(IaEngine(Toy.map(), Toy.Index(), Toy.Towers, Toy.manifest).station("jpn", history, now, 10).isEmpty())
    }

    @Test
    fun `an artist radio has at most one of every three songs by the artist`() {
        fun rec(id: Long, artist: String) = Recommendation(testTrack(id, artist = artist), RecommendationReason.Popular, 1f)
        val items = (1L..6L).map { rec(it, "Kenia Os") } + rec(7, "Kenia Os feat. Otro") + (10L..15L).map { rec(it, "Otro $it") }
        val result = IaStations.artistShare(items, "Kenia Os")
        val own = result.map { IaKeys.mainArtist(it.track.artist) == "kenia os" }
        assertTrue(own.first())
        assertTrue(own.windowed(IaStations.ARTIST_EVERY).all { window -> window.count { it } <= 1 })
        // Se terminan las de otros: no se rellena con más del artista.
        assertEquals(6, result.count { !IaKeys.mainArtist(it.track.artist).startsWith("kenia") })
        assertTrue(result.count { IaKeys.mainArtist(it.track.artist) == "kenia os" } <= (result.size + 2) / 3)
    }

    @Test
    fun `suggestions skip what is already in the playlist and other versions of it`() {
        val playlist =
            listOf(
                testTrack(1, title = "De Música Ligera", artist = "Soda Stereo"),
                testTrack(2, title = "Rayando el sol", artist = "Maná"),
            )
        val songs = listOf(
            IaSong(0, "Soda Stereo", "De Música Ligera - Remasterizado 2007", "a", false),
            IaSong(1, "Maná, Otro", "Rayando el sol (En vivo)", "b", false),
            IaSong(2, "Caifanes", "La Negra Tomasa", "c", false),
            IaSong(3, "Caifanes", "La Negra Tomasa (Live)", "d", false),
        )
        assertEquals(listOf("La Negra Tomasa"), IaStations.notInPlaylist(songs, playlist).map { it.title })
    }

    @Test
    fun `a playlist becomes a history with step 10 between all its songs`() {
        val history = IaStations.playlistHistory((1L..3L).map { testTrack(it) }, now)
        assertEquals(10, IaKeys.timeStep(IaStations.STEP_10_MS / 1000.0))
        assertEquals(listOf(now - 2 * IaStations.STEP_10_MS, now - IaStations.STEP_10_MS, now), history.map { it.startedAtMs })
        assertFalse(history.any { it.durationMs > 0 })
    }
}
