package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.Feedback
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Mood
import dev.angel.sonora.core.domain.model.PlayEndReason
import dev.angel.sonora.core.domain.model.PlayEvent
import dev.angel.sonora.core.domain.model.PlayOrigin
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.TasteSeed
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackFilter
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSort
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.domain.repository.BlockedArtists
import dev.angel.sonora.core.domain.repository.LibraryRepository
import dev.angel.sonora.core.testing.FakeArtistGenreSource
import dev.angel.sonora.core.testing.FakeArtistGenreStore
import dev.angel.sonora.core.testing.FakeAudioAnalyzer
import dev.angel.sonora.core.testing.FakeLibraryRepository
import dev.angel.sonora.core.testing.FakeNetworkStatus
import dev.angel.sonora.core.testing.FakeOnlineCatalog
import dev.angel.sonora.core.testing.FakeRelatedTracks
import dev.angel.sonora.core.testing.FakeSettingsRepository
import dev.angel.sonora.core.testing.FakeSignalStore
import dev.angel.sonora.core.testing.FakeSimilarArtists
import dev.angel.sonora.core.testing.FakeTasteStore
import dev.angel.sonora.core.testing.FakeTrackFeaturesStore
import dev.angel.sonora.core.testing.FakeVectorEngine
import dev.angel.sonora.core.testing.testFeatures
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.recommender.ia.IaPlay
import dev.angel.sonora.engine.recommender.ia.IaScorer
import dev.angel.sonora.engine.recommender.ia.IaScores
import dev.angel.sonora.engine.recommender.ia.IaSong
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Biblioteca de prueba: seis canciones de rock (artistas Faros y Ruta) que se parecen entre sí y seis de lo-fi
 * (Nube y Lluvia) que se parecen entre sí. El usuario escucha rock completo y salta lo-fi.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DefaultRecommenderTest {
    private val day = 1.days.inWholeMilliseconds
    private val now = 400 * day

    private val library = FakeLibraryRepository()
    private val features = FakeTrackFeaturesStore(library)
    private val signals = FakeSignalStore()
    private val taste = FakeTasteStore()
    private val catalog = FakeOnlineCatalog()
    private val settings = FakeSettingsRepository()
    private val vectors = FakeVectorEngine()
    private val similar = FakeSimilarArtists()
    private val related = FakeRelatedTracks()
    private val genreStore = FakeArtistGenreStore()
    private val genreSource = FakeArtistGenreSource()
    private val genres = ArtistGenreFill(genreStore, genreSource)

    private val rock = (1L..6L).map {
        testTrack(
            it,
            title = "Rock $it",
            artist = if (it % 2 ==
                0L
            ) {
                "Faros"
            } else {
                "Ruta"
            },
        ).copy(genre = "Rock")
    }
    private val lofi = (7L..12L).map {
        testTrack(
            it,
            title = "Lofi $it",
            artist = if (it % 2 ==
                0L
            ) {
                "Nube"
            } else {
                "Lluvia"
            },
        ).copy(genre = "Lo-Fi")
    }

    init {
        library.tracks.value = rock + lofi
        features.features.value =
            (
                rock.map { testFeatures(it.id.value, floatArrayOf(1f, 0.1f * it.id.value, 0f), energy = 0.8f, bpm = 128f) } +
                    lofi.map { testFeatures(it.id.value, floatArrayOf(0f, 0.1f * it.id.value, 1f), energy = 0.3f, bpm = 80f) }
                )
                .associateBy { it.trackId }
    }

    private fun event(id: Long, ago: Long, listened: Long, reason: PlayEndReason, origin: PlayOrigin = PlayOrigin.MANUAL) =
        PlayEvent(TrackId(id), now - ago, listened, 200_000, reason, origin, AudioOutput.SPEAKER)

    private fun listenToRock() {
        signals.events.value = (1L..4L).flatMap { id ->
            listOf(event(id, 3 * day + id, 200_000, PlayEndReason.COMPLETED), event(id, 10 * day + id, 200_000, PlayEndReason.COMPLETED))
        } + listOf(event(7, 3 * day, 5_000, PlayEndReason.SKIPPED), event(9, 4 * day, 5_000, PlayEndReason.SKIPPED))
        signals.feedback[TrackId(1)] = Feedback.LIKE to now - day
        signals.feedback[TrackId(11)] = Feedback.DISLIKE to now - day
    }

    private fun TestScope.recommender(
        online: Boolean = false,
        scope: CoroutineScope = backgroundScope,
        ia: IaScorer = IaScorer.NONE,
        network: FakeNetworkStatus = FakeNetworkStatus(online),
    ) = DefaultRecommender(
        loader = TasteModelLoader(
            library,
            features,
            signals,
            taste,
            vectors,
            FakeAudioAnalyzer(),
            RecommenderConfig(minClusters = 2, maxClusters = 2),
            network,
            RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        ),
        catalog = catalog,
        similarArtists = similar,
        relatedTracks = setOf(related),
        network = network,
        signals = signals,
        taste = taste,
        featureStore = features,
        analyzer = FakeAudioAnalyzer(),
        settings = settings,
        config = RecommenderConfig(minClusters = 2, maxClusters = 2, mixSize = 6),
        environment = RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
        scope = scope,
        blockedArtists = blocked,
        ia = ia,
    )

    /** La IA con respuestas fijas para las funciones nuevas (mejoras 5.2–5.4); no ordena ni filtra nada más. */
    private class MapScorer(
        private val near: List<IaSong>? = null,
        private val top: List<IaSong> = emptyList(),
        private val languages: List<String>? = null,
        private val station: List<IaSong> = emptyList(),
    ) : IaScorer {
        override suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long, explainFrom: List<Track>): IaScores? =
            null

        override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> = emptySet()

        override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = emptyList()

        override suspend fun near(seeds: List<Track>, limit: Int, rows: List<Int>, minSeeds: Int): List<IaSong>? = near

        override suspend fun artistTop(artist: String, limit: Int): List<IaSong> = top

        override suspend fun languages(history: List<IaPlay>, nowMs: Long): List<String>? = languages

        override suspend fun station(code: String, history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = station
    }

    private fun song(row: Int, artist: String, title: String, video: String? = "v$row") = IaSong(row, artist, title, video, aiMade = false)

    @Test
    fun `a song radio adds its map neighbours, without other versions of the seed, songs you have or without a video`() = runTest {
        listenToRock()
        val seed = rock[0]
        val near = listOf(
            song(1, "Otra Banda", "Canción A"),
            song(2, seed.artist, "${seed.title} (Remastered 2011)"),
            song(3, "Lluvia", "Lofi 11"),
            song(4, "Nadie", "Sin video", video = null),
        )
        // Internet no responde para la semilla: la radio sale igual con lo del mapa.
        val radio = recommender(online = true, ia = MapScorer(near = near)).radio(seed)
        val titles = radio.tracks.map { it.title }
        assertTrue("Canción A" in titles)
        assertFalse(titles.any { it.startsWith("${seed.title} (") || it == "Lofi 11" || it == "Sin video" })
        val neighbour = radio.items.first { it.track.title == "Canción A" }
        assertEquals(RecommendationReason.SimilarTo(seed.title, seed.artist), neighbour.reason)
    }

    @Test
    fun `an artist radio is mostly similar artists, at most one of every three songs is theirs`() = runTest {
        listenToRock()
        val top = (1..4).map { song(it, "Kenia Os", "Kenia $it") }
        val near = (10..17).map { song(it, "Parecida $it", "Tema $it") } + song(20, "Kenia Os", "Kenia 20")
        val mix = recommender(online = true, ia = MapScorer(near = near, top = top)).artistRadio("Kenia Os")
        assertEquals(MixKind.ARTIST_RADIO, mix.kind)
        val own = mix.tracks.map { it.artist == "Kenia Os" }
        assertTrue(mix.tracks.size >= 4)
        assertTrue(own.windowed(3).all { window -> window.count { it } <= 1 })
        assertTrue(mix.items.filter { it.track.artist != "Kenia Os" }.all { it.reason is RecommendationReason.RelatedArtist })
    }

    @Test
    fun `suggestions for a playlist never repeat its songs, and need the AI to know enough of them`() = runTest {
        listenToRock()
        val inList = testTrack(50, title = "Tema X", artist = "Banda").copy(
            source = TrackSource.YOUTUBE,
            uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "yx"),
        )
        assertEquals(null, recommender(online = true, ia = MapScorer(near = null)).playlistSuggestions("Mi lista", listOf(inList)))
        val near = listOf(song(1, "Banda", "Tema X (Remastered 2011)"), song(2, "Banda", "Tema X", video = "yx"), song(3, "Otra", "Tema Y"))
        val mix = recommender(online = true, ia = MapScorer(near = near)).playlistSuggestions("Mi lista", listOf(inList))
        assertEquals(MixKind.SUGGESTIONS, mix?.kind)
        assertEquals(listOf("Tema Y"), mix?.tracks?.map { it.title })
    }

    @Test
    fun `suggestions for a playlist bring at most two songs of each artist`() = runTest {
        listenToRock()
        val inList = testTrack(50, title = "Tema X", artist = "Banda").copy(
            source = TrackSource.YOUTUBE,
            uri = RemoteTrack.remoteUri(TrackSource.YOUTUBE, "yx"),
        )
        val near = (1..6).map { song(it, "Eve", "Eve $it") } + (7..9).map { song(it, "Otra $it", "Tema $it") }
        val mix = recommender(online = true, ia = MapScorer(near = near)).playlistSuggestions("Mi lista", listOf(inList))
        assertEquals(2, mix?.tracks?.count { it.artist == "Eve" })
        assertEquals(5, mix?.tracks?.size)
    }

    @Test
    fun `language stations only exist with the AI and bring its songs`() = runTest {
        listenToRock()
        assertEquals(null, recommender(online = true).languageStations())
        val ia = MapScorer(languages = listOf("jpn"), station = listOf(song(1, "Aimer", "Kataomoi"), song(2, "YOASOBI", "Idol")))
        val recommender = recommender(online = true, ia = ia)
        assertEquals(listOf("jpn"), recommender.languageStations())
        val mix = recommender.languageMix("jpn")
        assertEquals(MixKind.LANGUAGE, mix.kind)
        assertEquals("jpn", mix.label)
        assertEquals(setOf("Kataomoi", "Idol"), mix.tracks.map { it.title }.toSet())
    }

    /** Artistas bloqueados en memoria (en la app van en la base). */
    private val blocked = object : BlockedArtists {
        val names = mutableSetOf<String>()

        override suspend fun all(): Set<String> = names.toSet()

        override suspend fun block(artist: String) {
            names += artist
        }
    }

    @Test
    fun `a blocked artist leaves home, mixes and radios`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta")
        val recommender = recommender(online = true)
        recommender.refresh()
        assertTrue(recommender.observeHome().first().forYou!!.tracks.any { it.artist == "Faros" })

        recommender.blockArtist("Faros")
        recommender.refresh()
        val home = recommender.observeHome().first()
        assertFalse(home.forYou!!.tracks.any { it.artist == "Faros" })
        assertFalse(home.clusterMixes.any { mix -> mix.tracks.any { it.artist == "Faros" } })
        assertFalse(recommender.radio(rock[0]).tracks.drop(1).any { it.artist == "Faros" })
    }

    @Test
    fun `for you favours the rock the user listens to and never includes dislikes`() = runTest {
        listenToRock()
        val recommender = recommender()
        recommender.refresh()
        val home = recommender.observeHome().first()

        val forYou = assertNotNull(home.forYou).let { home.forYou!! }
        assertEquals(MixKind.FOR_YOU, forYou.kind)
        val ids = forYou.tracks.map { it.id.value }
        assertFalse(11L in ids)
        // Las dos que no ha escuchado del grupo de rock van antes que cualquier lo-fi.
        val firstLofi = ids.indexOfFirst { it >= 7 }.let { if (it < 0) ids.size else it }
        assertTrue(ids.indexOf(5L) in 0 until firstLofi)
        assertTrue(ids.indexOf(6L) in 0 until firstLofi)
        assertFalse(home.needsOnboarding)
        // El índice se guarda para la próxima actualización (se libera cuando se rehace; ver SharedVectorSpaceTest).
        assertEquals(1, vectors.built)
    }

    @Test
    fun `taste clusters are rebuilt and named after their top artists`() = runTest {
        listenToRock()
        recommender().refresh()
        val clusters = taste.clusters.value
        assertTrue(clusters.isNotEmpty())
        assertTrue(clusters.first().label.contains("Faros") || clusters.first().label.contains("Ruta"))
    }

    @Test
    fun `an ad that played does not shape the taste but still counts as recently played`() = runTest {
        listenToRock()
        // Del historial del dueño: un anuncio de Audius que sonó desde una recomendación de antes del filtro.
        val ad = testTrack(13, title = "Cindys Florida LLC Formations", artist = "Cindys Florida LLC Formations")
        library.tracks.value = rock + lofi + ad
        features.features.value = features.features.value + (ad.id to testFeatures(13, floatArrayOf(1f, 1.3f, 0f)))
        signals.events.value = signals.events.value + (1L..5L).map { event(13, it * day, 200_000, PlayEndReason.COMPLETED) }
        signals.feedback[ad.id] = Feedback.LIKE to now - day

        val loader = TasteModelLoader(
            library, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
            FakeNetworkStatus(false), RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        )
        loader.load(now, rebuildClusters = true).use { model ->
            assertFalse(ad.id in model.weights)
            assertTrue(model.artistWeights.keys.none { "cindys" in it })
            assertTrue(taste.clusters.value.none { "Cindys" in it.label })
            assertTrue("no se vuelve a servir enseguida", ad.id in model.lastPlayed)
            // Lo que sí es música sigue igual.
            assertTrue(model.artistWeights.getValue("faros") > 0f)
        }
    }

    @Test
    fun `similar to uses the latest liked song as the seed`() = runTest {
        listenToRock()
        val recommender = recommender()
        recommender.refresh()
        val similar = recommender.observeHome().first().similarTo!!
        assertEquals("Rock 1", similar.label)
        assertFalse(1L in similar.tracks.map { it.id.value })
        assertTrue(similar.tracks.first().genre == "Rock")
    }

    @Test
    fun `radio starts with the seed and follows with similar songs`() = runTest {
        listenToRock()
        val radio = recommender().radio(rock[1])
        assertEquals(MixKind.RADIO, radio.kind)
        assertEquals(2L, radio.tracks.first().id.value)
        assertEquals("Rock", radio.tracks[1].genre)
    }

    @Test
    fun `mood only keeps analysed songs in its energy and tempo range`() = runTest {
        listenToRock()
        val chill = recommender().mood(Mood.CHILL)
        assertTrue(chill.tracks.isNotEmpty())
        assertTrue(chill.tracks.all { it.genre == "Lo-Fi" })
    }

    @Test
    fun `cold start asks for tastes and seeds then drive recommendations`() = runTest {
        catalog.results[TrackSource.AUDIUS] = listOf(
            RemoteTrack(TrackSource.AUDIUS, "a1", "Bad Bunny en vivo", "Bad Bunny", durationMs = 180_000),
            RemoteTrack(TrackSource.AUDIUS, "a2", "Bad Bunny remix", "Bad Bunny", durationMs = 180_000),
        )
        val recommender = recommender(online = true)
        recommender.refresh()
        assertTrue(recommender.observeHome().first().needsOnboarding)

        recommender.saveSeeds(listOf(TasteSeed(TasteSeed.Kind.ARTIST, "Bad Bunny")))
        // Desde la 1.9.0 "Listo" cierra al instante y Inicio se rehace en segundo plano: se espera a que llegue.
        assertTrue(settings.current.value.recommendations.onboardingDone)
        val home = recommender.observeHome().first { !it.needsOnboarding }
        val remote = home.forYou!!.items.filter { it.track.source == TrackSource.AUDIUS }
        assertTrue(remote.isNotEmpty())
        assertEquals(RecommendationReason.Seed("Bad Bunny"), remote.first().reason)
    }

    @Test
    fun `offline recommendations only use songs on the phone`() = runTest {
        listenToRock()
        catalog.results[TrackSource.AUDIUS] = listOf(RemoteTrack(TrackSource.AUDIUS, "x", "Faros live", "Faros", durationMs = 1))
        val recommender = recommender(online = false)
        recommender.refresh()
        assertTrue(recommender.observeHome().first().forYou!!.tracks.all { it.source == TrackSource.LOCAL })
        assertTrue(catalog.searches.isEmpty())
    }

    @Test
    fun `skipping a recommended song early counts against the arm that chose it`() = runTest {
        listenToRock()
        val recommender = recommender()
        recommender.refresh()
        val served = taste.served.values.first()
        recommender.onPlayed(event(served.trackId.value, 0, 5_000, PlayEndReason.SKIPPED, PlayOrigin.RECOMMENDATION))
        assertEquals(1f to 2f, taste.arms.getValue(served.arm))
        recommender.onPlayed(event(served.trackId.value, 0, 200_000, PlayEndReason.COMPLETED, PlayOrigin.RECOMMENDATION))
        assertEquals(2f to 2f, taste.arms.getValue(served.arm))
        assertNotNull(recommender.explain(served.trackId))
    }

    @Test
    fun `paused history does not teach the bandit`() = runTest {
        listenToRock()
        val recommender = recommender()
        recommender.refresh()
        settings.updateRecommendations { it.copy(historyPaused = true) }
        val served = taste.served.values.first()
        recommender.onPlayed(event(served.trackId.value, 0, 5_000, PlayEndReason.SKIPPED, PlayOrigin.RECOMMENDATION))
        assertTrue(taste.arms.isEmpty())
    }

    @Test
    fun `forget me clears history, profile and seeds`() = runTest {
        listenToRock()
        taste.seeds.value = listOf(TasteSeed(TasteSeed.Kind.GENRE, "ROCK"))
        val recommender = recommender()
        recommender.refresh()
        recommender.forgetMe()
        assertTrue(signals.events.value.isEmpty())
        assertTrue(taste.seeds.value.isEmpty())
        assertTrue(taste.clusters.value.isEmpty())
        assertFalse(settings.current.value.recommendations.onboardingDone)
    }

    @Test
    fun `online songs that were played and analysed join the profile and can be recommended when online`() = runTest {
        listenToRock()
        val remote = testTrack(
            50,
            title = "Rock en línea",
            artist = "Faros",
        ).copy(source = TrackSource.AUDIUS, uri = "sonora://audius/x", genre = "Rock")
        library.extra.value = listOf(remote)
        features.put(testFeatures(50, floatArrayOf(1f, 0.55f, 0f), energy = 0.8f))
        signals.events.value += event(50, 2 * day, 200_000, PlayEndReason.COMPLETED)

        val offline = recommender(online = false).radio(rock[0])
        assertFalse(50L in offline.tracks.map { it.id.value })
        val online = recommender(online = true).radio(rock[0])
        assertTrue(50L in online.tracks.map { it.id.value })
    }

    @Test
    fun `a radio from a new song follows the youtube music radio, not unrelated songs of your history`() = runTest {
        listenToRock()
        // Una canción de tu historial, analizada, sin nada que ver con la buscada.
        val history = testTrack(50, title = "Otra cosa", artist = "Lejana")
            .copy(source = TrackSource.AUDIUS, uri = "sonora://audius/otra", genre = "Lo-Fi")
        library.extra.value = listOf(history)
        features.put(testFeatures(50, floatArrayOf(0f, 0.5f, 1f), energy = 0.3f))
        signals.events.value += event(50, 2 * day, 200_000, PlayEndReason.COMPLETED)
        // La buscada: nueva, sin analizar.
        val seed = testTrack(60, title = "Buscada", artist = "Nueva").copy(source = TrackSource.AUDIUS, uri = "sonora://audius/buscada")
        related.related["Buscada"] = (1..12).map { remote("p$it", "Parecida $it", "Afín $it") }
        similar.similar["Nueva"] = listOf("Lejana")
        catalog.results[TrackSource.AUDIUS] = listOf(remote("l1", "Lejana en línea", "Lejana"))

        val radio = recommender(online = true).radio(seed)

        assertEquals(60L, radio.tracks.first().id.value)
        assertEquals("Parecida 1", radio.tracks[1].title)
        assertFalse("historial ajeno", 50L in radio.tracks.map { it.id.value })
        // Con la radio completa no se rellena con artistas "similares".
        assertFalse(radio.tracks.any { it.artist == "Lejana" })
    }

    @Test
    fun `with the online radio, a song of your history that only sounds alike does not come in`() = runTest {
        listenToRock()
        // Suena casi igual que "Rock 1" (mismo vector) pero es de otro artista y otro género: no tiene nada que ver.
        val lookalike = testTrack(50, title = "Meditación", artist = "Lejana")
            .copy(source = TrackSource.AUDIUS, uri = "sonora://audius/meditacion", genre = "New Age")
        library.extra.value = listOf(lookalike)
        features.put(testFeatures(50, floatArrayOf(1f, 0.1f, 0f), energy = 0.8f, bpm = 128f))
        signals.events.value += event(50, 2 * day, 200_000, PlayEndReason.COMPLETED)
        related.related["Rock 1"] = (1..12).map { remote("p$it", "Parecida $it", "Afín $it") }

        val radio = recommender(online = true).radio(rock[0]).tracks
        assertFalse(radio.any { it.id.value == 50L })
        assertTrue("manda la radio en línea", radio.any { it.title.startsWith("Parecida") })
    }

    @Test
    fun `artists similar to your favourites come in with their own reason`() = runTest {
        listenToRock()
        similar.similar["Faros"] = listOf("Ruta", "Soda Stereo")
        catalog.results[TrackSource.AUDIUS] =
            listOf(RemoteTrack(TrackSource.AUDIUS, "s1", "Soda Stereo en vivo", "Soda Stereo", durationMs = 200_000))

        val recommender = recommender(online = true)
        recommender.refresh()
        val items = recommender.observeHome().first().forYou!!.items

        assertTrue(items.any { it.reason == RecommendationReason.RelatedArtist("Soda Stereo", "Faros") })
        // "Ruta" ya está en tu perfil: no se busca como artista "nuevo" (solo como uno de tus top).
        assertEquals(1, catalog.searches.count { it == "Ruta" })
    }

    private fun remote(id: String, title: String, artist: String, duration: Long = 200_000) =
        RemoteTrack(TrackSource.AUDIUS, id, title, artist, durationMs = duration)

    /** Cinco canciones en línea por artista: alcanza para que cada lista se llene. */
    private fun onlineCatalog(vararg artists: String) {
        catalog.results[TrackSource.AUDIUS] = artists.flatMap { artist ->
            (1..5).map { remote("${artist}_$it", "$artist en línea $it", artist) }
        }
    }

    @Test
    fun `with internet nothing on the phone is recommended, only online music`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta", "Soda Stereo")
        val recommender = recommender(online = true)
        recommender.refresh()
        val home = recommender.observeHome().first()

        // Como en YouTube Music, "Mi mix" y "Replay" llevan también tus favoritas; lo demás es solo en línea.
        val mixes = listOfNotNull(home.forYou, home.similarTo, home.discoveries)
        assertTrue(mixes.isNotEmpty())
        assertTrue(home.forYou!!.tracks.isNotEmpty())
        mixes.flatMap { it.tracks }.forEach { track ->
            assertTrue("${track.title} viene del teléfono", track.source == TrackSource.AUDIUS)
        }
        assertTrue(home.clusterMixes.filter { it.kind == MixKind.CLUSTER }.all { mix -> mix.tracks.any { it.isRemote } })
        assertFalse(home.fromPhone)
    }

    @Test
    fun `when the connection comes back Home stops showing only the phone`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta", "Soda Stereo")
        val network = FakeNetworkStatus(online = false)
        val recommender = recommender(network = network)
        recommender.refresh()
        val seen = mutableListOf<Boolean>()
        backgroundScope.launch { recommender.observeHome().collect { seen += it.fromPhone } }
        runCurrent()
        assertEquals(listOf(true), seen)

        network.canStream.value = true
        assertFalse(recommender.observeHome().first { !it.fromPhone }.fromPhone)
    }

    @Test
    fun `a song you already have is not recommended even from another source with another name`() = runTest {
        listenToRock()
        catalog.results[TrackSource.AUDIUS] = listOf(
            remote("dup1", "Ruta - Rock 1 (Official Video)", "Ruta VEVO"),
            remote("dup2", "ROCK 2 [Lyrics]", "Faros"),
            remote("new1", "Faros en vivo nueva", "Faros"),
        )
        val recommender = recommender(online = true)
        recommender.refresh()
        val titles = recommender.observeHome().first().forYou!!.tracks.map { it.title }

        assertEquals(listOf("Faros en vivo nueva"), titles)
    }

    @Test
    fun `each of your mixes is a different genre you listen to, not all of the same one`() = runTest {
        listenToRock()
        // También lo-fi: Nube (8, 10 y 12) completas varias veces.
        signals.events.value = signals.events.value + listOf(8L, 10L, 12L).flatMap { id ->
            listOf(event(id, 2 * day + id, 200_000, PlayEndReason.COMPLETED), event(id, 5 * day + id, 200_000, PlayEndReason.COMPLETED))
        }
        onlineCatalog("Faros", "Ruta", "Nube")
        val recommender = recommender(online = true)
        recommender.refresh()
        val mixes = recommender.observeHome().first().clusterMixes.filter { it.kind == MixKind.CLUSTER }

        val genresOfMixes = mixes.map { mix -> mix.tracks.map { if (it.artist == "Nube") "lofi" else "rock" }.toSet() }
        assertTrue("mixes: ${mixes.map { m -> m.tracks.map { it.artist } }}", setOf("rock") in genresOfMixes)
        assertTrue("mixes: ${mixes.map { m -> m.tracks.map { it.artist } }}", setOf("lofi") in genresOfMixes)
    }

    @Test
    fun `songs without a genre tag take the genre of their artist for your mixes`() = runTest {
        // Lo de Nube no trae etiqueta, pero ya se sabe que Nube es lo-fi (iTunes o la búsqueda de carátulas).
        library.tracks.value = rock + lofi.map { it.copy(genre = null) }
        genreStore.genres["nube"] = "lo-fi, chillhop"
        listenToRock()
        signals.events.value = signals.events.value + listOf(8L, 10L, 12L).flatMap { id ->
            listOf(event(id, 2 * day + id, 200_000, PlayEndReason.COMPLETED), event(id, 5 * day + id, 200_000, PlayEndReason.COMPLETED))
        }
        onlineCatalog("Faros", "Ruta", "Nube")
        val recommender = recommender(online = true)
        recommender.refresh()
        val mixes = recommender.observeHome().first().clusterMixes.filter { it.kind == MixKind.CLUSTER }

        val genresOfMixes = mixes.map { mix -> mix.tracks.map { if (it.artist == "Nube") "lofi" else "rock" }.toSet() }
        assertTrue("mixes: ${mixes.map { m -> m.tracks.map { it.artist } }}", setOf("lofi") in genresOfMixes)
        assertTrue("mixes: ${mixes.map { m -> m.tracks.map { it.artist } }}", setOf("rock") in genresOfMixes)
    }

    @Test
    fun `your mixes and similar to are made of online music from your taste`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta")
        related.related["Rock 1"] = (1..6).map { remote("next$it", "Siguiente $it", "Banda Nueva $it") }
        val recommender = recommender(online = true)
        recommender.refresh()
        val home = recommender.observeHome().first()

        assertTrue(home.clusterMixes.isNotEmpty())
        // Cada Mi mix: canciones nuevas en línea de tu gusto, intercaladas con tus favoritas.
        assertTrue(
            home.clusterMixes.filter { it.kind == MixKind.CLUSTER }.all { mix ->
                mix.tracks.count { it.isRemote } >=
                    mix.tracks.size / 2
            },
        )
        val similarTo = home.similarTo!!
        assertEquals("Rock 1", similarTo.label)
        assertTrue(similarTo.tracks.all { it.isRemote })
        assertTrue(similarTo.tracks.any { it.title.startsWith("Siguiente") })
    }

    @Test
    fun `what the platform suggests after your songs comes with its reason`() = runTest {
        listenToRock()
        related.related["Rock 1"] = listOf(remote("n1", "Siguiente", "Banda Nueva"))
        val recommender = recommender(online = true)
        recommender.refresh()

        assertTrue("Rock 1" in related.asked)
        val item = recommender.observeHome().first().forYou!!.items.single { it.track.title == "Siguiente" }
        assertTrue(item.reason is RecommendationReason.SimilarTo)
    }

    @Test
    fun `a song suggested by several of your queries beats one suggested by a single query`() = runTest {
        listenToRock()
        related.related["Rock 1"] = listOf(remote("a", "Faros varias", "Faros"), remote("b", "Una sola", "Otra Banda"))
        catalog.results[TrackSource.AUDIUS] = listOf(remote("a", "Faros varias", "Faros"))
        val recommender = recommender(online = true)
        recommender.refresh()
        val titles = recommender.observeHome().first().forYou!!.tracks.map { it.title }

        assertTrue(titles.indexOf("Faros varias") < titles.indexOf("Una sola"))
    }

    @Test
    fun `hour long compilations, trailers and karaokes are not recommended`() = runTest {
        listenToRock()
        catalog.results[TrackSource.AUDIUS] = listOf(
            remote("h", "Faros 2 horas", "Faros", duration = 7_200_000),
            remote("t", "Faros avance", "Faros", duration = 15_000),
            remote("k", "Faros karaoke version", "Faros"),
            remote("a", "Faros full album", "Faros"),
            remote("ok", "Faros canción", "Faros"),
        )
        val recommender = recommender(online = true)
        recommender.refresh()
        assertEquals(listOf("Faros canción"), recommender.observeHome().first().forYou!!.tracks.map { it.title })
    }

    @Test
    fun `one artist does not take over the list while others have songs`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta", "Zeta")
        catalog.results[TrackSource.AUDIUS] = catalog.results.getValue(TrackSource.AUDIUS) +
            (6..12).map { remote("Faros_$it", "Faros en línea $it", "Faros") }
        val recommender = recommender(online = true)
        recommender.refresh()
        val byArtist = recommender.observeHome().first().forYou!!.tracks.groupingBy { it.artist }.eachCount()

        assertTrue(byArtist.toString(), byArtist.getValue("Faros") <= 3)
    }

    @Test
    fun `an artist you always skip or dislike is not recommended`() = runTest {
        listenToRock()
        signals.feedback[TrackId(7)] = Feedback.DISLIKE to now - day
        signals.feedback[TrackId(9)] = Feedback.DISLIKE to now - day
        catalog.results[TrackSource.AUDIUS] = listOf(remote("x", "Lluvia nueva", "Lluvia"), remote("y", "Faros nueva", "Faros"))
        val recommender = recommender(online = true)
        recommender.refresh()

        assertEquals(listOf("Faros nueva"), recommender.observeHome().first().forYou!!.tracks.map { it.title })
    }

    @Test
    fun `when no catalog answers the phone is used and the screen is told`() = runTest {
        listenToRock()
        catalog.failing = setOf(TrackSource.AUDIUS)
        val recommender = recommender(online = true)
        recommender.refresh()
        val home = recommender.observeHome().first()

        assertTrue(home.fromPhone)
        assertTrue(home.forYou!!.tracks.isNotEmpty())
        assertTrue(home.forYou!!.tracks.all { it.source == TrackSource.LOCAL })
    }

    @Test
    fun `swiping home shows a round that was already ready, with other songs`() = runTest {
        listenToRock()
        // Radios de YouTube Music largas y variadas para tus favoritas: alcanza para varias tandas.
        (1..6).forEach { seed ->
            related.related["Rock $seed"] = (1..20).map { remote("r${seed}_$it", "Radio $seed-$it", "Afín ${(seed * 20 + it) % 30}") }
        }
        catalog.results[TrackSource.AUDIUS] = listOf("Faros", "Ruta").flatMap { artist ->
            (1..30).map { remote("${artist}_$it", "$artist en línea $it", artist) }
        }
        // Las tandas se arman en segundo plano: con el alcance de la prueba, advanceUntilIdle las espera.
        val recommender = recommender(online = true, scope = this)
        recommender.refresh()
        advanceUntilIdle()
        val before = recommender.observeHome().first()
        assertTrue("tandas listas: ${before.upcoming.size}", before.upcoming.isNotEmpty())
        val ready = before.upcoming.first().tracks.map { it.id }

        recommender.refreshNow()
        val after = recommender.observeHome().first()

        assertEquals("sale la tanda ya armada", ready, after.forYou!!.tracks.map { it.id })
        val shownBefore = before.forYou!!.tracks.mapTo(HashSet()) { it.id }
        assertTrue("ninguna se repite", after.forYou!!.tracks.none { it.id in shownBefore })
    }

    @Test
    fun `an artist search keeps only that artist, not others whose name contains it`() = runTest {
        listenToRock()
        // Como resultados de búsqueda de YouTube (las tendencias del catálogo de prueba devuelven todo).
        catalog.sources.value = setOf(TrackSource.YOUTUBE)
        catalog.results[TrackSource.YOUTUBE] = listOf(
            remote("f1", "Faros en línea", "FarosVEVO"),
            remote("f2", "Faros y amigos", "Faros, Ruta"),
            remote("x1", "Faros del norte", "Banda Los Faros del Norte"),
        )
        val recommender = recommender(online = true)
        recommender.refresh()
        val titles = recommender.observeHome().first().forYou!!.tracks.map { it.title }

        assertTrue(titles.toString(), "Faros en línea" in titles && "Faros y amigos" in titles)
        assertFalse(titles.toString(), "Faros del norte" in titles)
    }

    @Test
    fun `what was recommended and ignored makes room for something else`() = runTest {
        listenToRock()
        // Más canciones de tus artistas de las que caben en todas las listas: hay por cuál rotar.
        catalog.results[TrackSource.AUDIUS] = listOf("Faros", "Ruta").flatMap { artist ->
            (1..20).map { remote("${artist}_$it", "$artist en línea $it", artist) }
        }
        val recommender = recommender(online = true)
        recommender.refresh()
        val first = recommender.observeHome().first().forYou!!.tracks.map { it.id }

        recommender.refresh()
        val second = recommender.observeHome().first().forYou!!.tracks.map { it.id }

        assertTrue("Inicio no cambió: $first y $second; recordadas ${taste.servedSince(0).size}", first.toSet() != second.toSet())
    }

    @Test
    fun `when opening the app the last online recommendations show while catalogs answer`() = runTest {
        listenToRock()
        onlineCatalog("Faros", "Ruta", "Zeta")
        val previous = recommender(online = true)
        previous.refresh()
        val shown = taste.served.keys
        // La base guarda las canciones en línea que se recomendaron.
        library.extra.value = previous.observeHome().first().let { home ->
            listOfNotNull(home.forYou, home.similarTo, home.discoveries).plus(home.clusterMixes).flatMap { it.tracks }.distinctBy { it.id }
        }

        val loader = TasteModelLoader(
            library, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
            FakeNetworkStatus(true), RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        )
        val config = RecommenderConfig(mixSize = 6)
        loader.load(now, rebuildClusters = false).use { model ->
            val last = MixBuilder(model, config.baseWeights, config, externalOnly = true).lastServed()!!
            assertTrue(last.tracks.all { it.id in shown && it.isRemote })
        }
    }

    @Test
    fun `with mobile data fewer queries are made`() = runTest {
        listenToRock()
        val onWifi = FakeOnlineCatalog().also { it.results[TrackSource.AUDIUS] = emptyList() }
        val metered = FakeNetworkStatus(online = true, metered = true)
        val build = { network: FakeNetworkStatus, source: FakeOnlineCatalog ->
            DefaultRecommender(
                loader = TasteModelLoader(
                    library, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
                    network, RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
                    genres,
                    backgroundScope,
                ),
                catalog = source,
                similarArtists = similar,
                relatedTracks = setOf(related),
                network = network,
                signals = signals,
                taste = taste,
                featureStore = features,
                analyzer = FakeAudioAnalyzer(),
                settings = settings,
                config = RecommenderConfig(minClusters = 2, maxClusters = 2, mixSize = 6, seedArtists = 4),
                environment = RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
                scope = backgroundScope,
            )
        }
        val onData = FakeOnlineCatalog().also { it.results[TrackSource.AUDIUS] = emptyList() }
        build(metered, onData).refresh()
        build(FakeNetworkStatus(online = true), onWifi).refresh()

        assertTrue("${onData.searches} contra ${onWifi.searches}", onData.searches.size <= onWifi.searches.size)
    }

    @Test
    fun `the library is read once while in use, follows changes and is read again after a while idle`() = runTest {
        listenToRock()
        var reads = 0
        val counting = object : LibraryRepository by library {
            override fun observeTracks(filter: TrackFilter, sort: TrackSort) = library.observeTracks(filter, sort).onStart { reads++ }
        }
        val loader = TasteModelLoader(
            counting, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
            FakeNetworkStatus(false), RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        )
        loader.load(now, rebuildClusters = false).use { }
        loader.load(now, rebuildClusters = false).use { }
        assertEquals("dos cargas seguidas leen la biblioteca una vez", 1, reads)

        // Un Me gusta cambia la biblioteca y la base vuelve a emitir: la siguiente carga lo ve sin releer.
        val liked = library.tracks.value.first().copy(liked = true)
        library.tracks.value = listOf(liked) + library.tracks.value.drop(1)
        testScheduler.runCurrent()
        loader.load(now, rebuildClusters = false).use { model -> assertTrue(model.tracks.getValue(liked.id).liked) }
        assertEquals(1, reads)

        // Sin uso un buen rato se suelta; la siguiente carga vuelve a leer y obtiene lo actual.
        advanceTimeBy(TasteModelLoader.KEEP_LIBRARY_MS + 1)
        val renamed = liked.copy(title = "Nombre nuevo")
        library.tracks.value = listOf(renamed) + library.tracks.value.drop(1)
        loader.load(now, rebuildClusters = false).use { model -> assertEquals("Nombre nuevo", model.tracks.getValue(liked.id).title) }
        assertEquals(2, reads)
    }

    @Test
    fun `a library that could not be read fails right away and works again later, instead of waiting forever`() = runTest {
        listenToRock()
        var full = true
        val failing = object : LibraryRepository by library {
            override fun observeTracks(filter: TrackFilter, sort: TrackSort) =
                library.observeTracks(filter, sort).onStart { if (full) error("database or disk is full") }
        }
        val loader = TasteModelLoader(
            failing, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
            FakeNetworkStatus(false), RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        )
        repeat(2) {
            val failure = runCatching { loader.load(now, rebuildClusters = false) }.exceptionOrNull()
            assertEquals("database or disk is full", failure?.message)
        }

        full = false
        advanceTimeBy(TasteModelLoader.READ_AGAIN_MS + 1)
        loader.load(now, rebuildClusters = false).use { model -> assertTrue(model.tracks.isNotEmpty()) }
    }

    @Test
    fun `without a live session the profile of this time of day is used`() = runTest {
        listenToRock() // escuchas de hace días, justo antes de la medianoche UTC (franja de la noche)
        val loader = TasteModelLoader(
            library, features, signals, taste, vectors, FakeAudioAnalyzer(), RecommenderConfig(minClusters = 2, maxClusters = 2),
            FakeNetworkStatus(false), RecommenderEnvironment({ now }, Random(1), ZoneOffset.UTC),
            genres,
            backgroundScope,
        )
        val hour = 3_600_000L
        loader.load(now - 2 * hour, rebuildClusters = false).use { model ->
            assertTrue(model.sessionFromTimeOfDay)
            assertNotNull(model.session)
        }
        // A otra hora del día no hay suficiente historia en esa franja.
        loader.load(now + 12 * hour, rebuildClusters = false).use { model ->
            assertFalse(model.sessionFromTimeOfDay)
        }
    }

    @Test
    fun `time of day bands`() {
        val hour = 3_600_000L
        assertEquals(TimeOfDay.NIGHT, TimeOfDay.of(3 * hour, ZoneOffset.UTC))
        assertEquals(TimeOfDay.MORNING, TimeOfDay.of(7 * hour, ZoneOffset.UTC))
        assertEquals(TimeOfDay.AFTERNOON, TimeOfDay.of(13 * hour, ZoneOffset.UTC))
        assertEquals(TimeOfDay.EVENING, TimeOfDay.of(20 * hour, ZoneOffset.UTC))
        // La franja es la de la zona del teléfono, no UTC.
        assertEquals(TimeOfDay.EVENING, TimeOfDay.of(3 * hour, ZoneOffset.ofHours(-6)))
    }
}
