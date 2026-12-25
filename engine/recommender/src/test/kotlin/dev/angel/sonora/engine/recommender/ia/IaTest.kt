package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.model.Mix
import dev.angel.sonora.core.domain.model.MixKind
import dev.angel.sonora.core.domain.model.Recommendation
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.domain.model.RemoteTrack
import dev.angel.sonora.core.domain.model.SongMatch
import dev.angel.sonora.core.domain.model.SongNames
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.model.TrackSource
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.engine.recommender.IaRanking
import dev.angel.sonora.engine.recommender.TasteModel
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La IA de recomendaciones (ADR 0035), sin LiteRT ni Android: lo que tiene que dar igual que en la PC. */
class IaKeysTest {
    /** Los mismos ejemplos que `prueba.json` (`normalizacion`). */
    @Test
    fun `clave normalizes like the PC`() {
        val cases = mapOf(
            "Café Tacvba" to "cafe tacvba",
            "D.A.N.C.E." to "d a n c e",
            "Soda Stereo - De Música Ligera - Remasterizado 2007" to "soda stereo de musica ligera remasterizado 2007",
            "Beyoncé" to "beyonce",
            "Sigur Rós" to "sigur ros",
            "AC/DC" to "ac dc",
            "Ñengo Flow" to "nengo flow",
            "Mötley Crüe" to "motley crue",
            "  Hello,   World!  " to "hello world",
            "Ｆｕｌｌｗｉｄｔｈ" to "fullwidth",
            "が ぎ ぐ" to "か き く",
            "ウワサのあの子" to "ウワサのあの子",
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, IaKeys.clave(text)) }
    }

    /** Los mismos de `prueba.json` (`escalones`). */
    @Test
    fun `time steps match the PC`() {
        val cases = listOf(0.0 to 1, 29.0 to 1, 30.0 to 2, 37.5 to 3, 60.0 to 5, 240.0 to 11, 86_400.0 to 37, 1e9 to 63)
        cases.forEach { (seconds, step) -> assertEquals("$seconds s", step, IaKeys.timeStep(seconds)) }
    }

    @Test
    fun `main artist and base title join versions of the same song`() {
        assertEquals("the weeknd", IaKeys.mainArtist("The Weeknd feat. Daft Punk"))
        assertEquals("the weeknd", IaKeys.mainArtist("The Weeknd, Ariana Grande"))
        assertEquals(IaKeys.version("Calvin Harris", "Feel So Close"), IaKeys.version("Calvin Harris", "Feel So Close - Radio Edit"))
        assertEquals(IaKeys.version("Daft Punk", "One More Time"), IaKeys.version("Daft Punk", "One More Time (Remastered)"))
    }
}

class SongMapTest {
    private fun map(rows: Int, dim: Int, scales: FloatArray, data: ByteArray, magic: String = "SURCOIA1", format: Int = 1): ByteBuffer {
        val buffer = ByteBuffer.allocate(8 + 12 + rows * 4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(magic.toByteArray(Charsets.US_ASCII)).putInt(format).putInt(rows).putInt(dim)
        scales.forEach { buffer.putFloat(it) }
        buffer.put(data)
        return buffer
    }

    @Test
    fun `reads each row as int8 times its scale`() {
        val songs = SongMap(map(2, 3, floatArrayOf(0.5f, 2f), byteArrayOf(1, -2, 4, 10, 0, -1)))
        assertEquals(2, songs.rows)
        assertEquals(3, songs.dim)
        val out = FloatArray(4)
        songs.vector(1, out, offset = 1)
        assertArrayEquals(floatArrayOf(0f, 20f, 0f, -2f), out, 1e-6f)
        songs.vector(0, out)
        assertArrayEquals(floatArrayOf(0.5f, -1f, 2f), out.copyOf(3), 1e-6f)
    }

    @Test(expected = IOException::class)
    fun `another file is rejected`() {
        SongMap(map(1, 1, floatArrayOf(1f), byteArrayOf(1), magic = "SURCOIA2"))
    }

    @Test(expected = IOException::class)
    fun `an unknown format is rejected`() {
        SongMap(map(1, 1, floatArrayOf(1f), byteArrayOf(1), format = 2))
    }

    @Test(expected = IOException::class)
    fun `a cut file is rejected`() {
        SongMap(map(2, 3, floatArrayOf(1f, 1f), byteArrayOf(1, 2, 3)))
    }

    @Test(expected = IOException::class)
    fun `a row count that overflows the offsets is rejected instead of crashing later`() {
        // 2^29 + 1 filas: `filas * 4` en Int da la vuelta a negativo y antes pasaba la comprobación de tamaño.
        val buffer = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("SURCOIA1".toByteArray(Charsets.US_ASCII)).putInt(1).putInt((1 shl 29) + 1).putInt(1)
        SongMap(buffer)
    }
}

class IaManifestTest {
    /** Como lo escribe la PC (2026-11-29-paso596k), recortado. */
    private val real = """
        {"formato": 1, "modelo": "surco-ia", "version": "2026-11-29-paso596k", "historial": 50, "dim_entrada": 128,
         "dim_salida": 256, "escalones_tiempo": 64, "lote_canciones": 500,
         "usuario.tflite": {"entradas": [{"nombre": "historial", "forma": [1, 50, 128], "tipo": "float32"},
                                         {"nombre": "tiempo", "forma": [1, 50, 64], "tipo": "float32"}],
                            "salidas": [{"nombre": "Identity", "forma": [1, 50, 256], "tipo": "float32"}]},
         "cancion.tflite": {"entradas": [{"nombre": "vectores", "forma": [500, 128]}],
                            "salidas": [{"nombre": "Identity", "forma": [500, 256]}]},
         "archivos": {"mapa.bin": {"bytes": 264035924, "sha256": "154A88ACC4"}}}
    """.trimIndent()

    @Test
    fun `reads the manifest the PC writes`() {
        val manifest = assertNotNull(IaManifest.parse(real))
        assertEquals(1, manifest.format)
        assertEquals("2026-11-29-paso596k", manifest.version)
        val sizes = listOf(manifest.history, manifest.inputDim, manifest.outputDim, manifest.timeSteps, manifest.songBatch)
        assertEquals(listOf(50, 128, 256, 64, 500), sizes)
        assertEquals("154a88acc4", manifest.files.getValue("mapa.bin").sha256)
        assertEquals(264_035_924L, manifest.files.getValue("mapa.bin").bytes)
        val user = manifest.models.getValue(IaManifest.USER_MODEL)
        assertEquals(listOf("historial", "tiempo"), user.inputs.map { it.name })
        assertEquals(listOf(1, 50, 256), user.outputs.single().shape)
        assertEquals(listOf(500, 128), manifest.models.getValue(IaManifest.SONG_MODEL).inputs.single().shape)
    }

    @Test
    fun `a manifest without sizes or that is not JSON is not used`() {
        assertNull(IaManifest.parse("""{"formato": 1, "version": "x"}"""))
        assertNull(IaManifest.parse("no es json"))
    }

    private fun <T> assertNotNull(value: T?): T {
        assertTrue(value != null)
        return value!!
    }
}

/** Un mapa de 4 canciones de 2 números, torres de juguete (la del usuario devuelve el historial tal cual). */
class IaEngineTest {
    private val manifest = IaManifest(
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
    private val map = SongMap(
        ByteBuffer.allocate(8 + 12 + 4 * 4 + 8).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("SURCOIA1".toByteArray()).putInt(1).putInt(4).putInt(2)
            repeat(4) { putFloat(1f) }
            put(byteArrayOf(1, 0, 0, 1, 1, 1, -1, 0))
        },
    )

    private class Towers : IaTowers {
        var lastTime: FloatArray? = null

        override fun user(history: FloatArray, time: FloatArray): FloatArray = history.also { lastTime = time }

        override fun songs(vectors: FloatArray): FloatArray = vectors

        override fun close() = Unit
    }

    private class Index(private val rows: Map<Long, Int>, private val ai: Set<Int> = emptySet()) : SongIndex {
        override fun row(track: Track): Int? = rows[track.id.value]

        override fun aiMade(row: Int): Boolean = row in ai

        override fun song(row: Int): IaSong? = IaSong(row, "Artista $row", "Canción $row", "yt$row", row in ai)

        override val aiArtists: Set<String> = setOf("bot musical")

        override fun close() = Unit
    }

    private val towers = Towers()
    private val engine = IaEngine(map, Index(mapOf(1L to 0, 2L to 1, 3L to 2, 4L to 3)), towers, manifest)

    @Test
    fun `the user is the last song of the history in the map`() {
        val user = engine.userFromRows(listOf(0, 1), listOf(1, 1))
        assertArrayEquals(floatArrayOf(0f, 1f), user, 0f)
        assertNull(engine.userFromRows(emptyList(), emptyList()))
    }

    @Test
    fun `scores are dot products, by batches padded with zeros`() {
        assertEquals(listOf(1f, 0f, 1f), engine.scoreRows(floatArrayOf(1f, 0f), listOf(0, 1, 2)))
    }

    @Test
    fun `candidates outside the map get the median`() {
        val scores = engine.score(floatArrayOf(1f, 1f), listOf(testTrack(1), testTrack(2), testTrack(3), testTrack(9)))
        assertEquals(1f, scores.of(TrackId(1)), 0f)
        assertEquals(2f, scores.of(TrackId(3)), 0f)
        assertEquals(scores.median, scores.of(TrackId(9)), 0f)
    }

    @Test
    fun `time steps go between one play and the next and up to now for the last one`() {
        val history = listOf(IaPlay(testTrack(1), 0, 200_000), IaPlay(testTrack(9), 10_000, 200_000), IaPlay(testTrack(2), 240_000, 0))
        assertNotNull(engine.user(history, nowMs = 300_000))
        val time = towers.lastTime!!
        // La 9 no está en el mapa: la 1 va hasta la 2 (240 s → 11); la 2 no dice cuánto dura (10).
        assertEquals(1f, time[11], 0f)
        assertEquals(1f, time[64 + 10], 0f)
    }

    @Test
    fun `no play of the history in the map means no AI`() {
        assertNull(engine.user(listOf(IaPlay(testTrack(9), 0, 1)), nowMs = 1))
    }

    @Test
    fun `AI-made music is filtered by its row or by its artist, in the map or not`() {
        val index = Index(mapOf(1L to 0), ai = setOf(0))
        assertTrue(index.isAiMade(testTrack(1), index.aiArtists))
        assertTrue(index.isAiMade(testTrack(5, artist = "Bot Musical feat. Alguien"), index.aiArtists))
        assertFalse(index.isAiMade(testTrack(6, artist = "Soda Stereo"), index.aiArtists))
        // Sin la base (no abrió), con la lista guardada de artistas.
        assertTrue(null.isAiMade(testTrack(5, artist = "Bot Musical"), setOf("bot musical")))
    }
}

class IaRankingTest {
    private fun mix(vararg tracks: Track) =
        Mix("m", MixKind.FOR_YOU, "", tracks.map { Recommendation(it, RecommendationReason.SimilarTo("t", "a"), 1f) })

    private class Scorer(private val scores: IaScores?, private val ai: Set<TrackId>) : IaScorer {
        override suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long, explainFrom: List<Track>): IaScores? =
            scores

        override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> =
            ai.filterTo(HashSet()) { id -> candidates.any { it.id == id } }

        override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = emptyList()
    }

    @Test
    fun `without a model nothing changes`() {
        val ranking = IaRanking(IaScorer.NONE)
        val same = mix(testTrack(1, title = "Eres"), testTrack(2, title = "Eres (En vivo)"))
        assertTrue(ranking.filter(same) === same)
    }

    @Test
    fun `the same song is never twice in a mix, even without the AI`() {
        val ranking = IaRanking(IaScorer.NONE)
        val repeated = mix(testTrack(1, title = "Eres"), testTrack(2, title = "Otra"), testTrack(1, title = "Eres"))
        assertEquals(listOf(1L, 2L), ranking.filter(repeated).items.map { it.track.id.value })
    }

    @Test
    fun `AI-made music and repeated versions are removed when the AI ranks`() = runBlocking {
        val ranking = IaRanking(Scorer(IaScores(emptyMap()), setOf(TrackId(3))))
        val tracks = listOf(testTrack(1, title = "Eres"), testTrack(2, title = "Eres (En vivo)"), testTrack(3, title = "Otra"))
        val model = TasteModel(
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
            nowMs = 0,
        )
        assertNotNull(ranking.scores(model, tracks))
        assertEquals(listOf(1L), ranking.filter(mix(*tracks.toTypedArray())).items.map { it.track.id.value })
    }
}

/** Los nombres de los archivos del teléfono, limpios para encontrarlos en el mapa (casos reales del 29/11). */
class IaNamesTest {
    private fun keys(artist: String, title: String) = SongNames.variants(artist, title).map { (a, t) -> IaKeys.clave(a) to IaKeys.clave(t) }

    @Test
    fun `track numbers and web pages are removed`() {
        assertTrue("camila" to "dejarte de amar" in keys("Camila", "05.  Dejarte De Amar (Www.FlowActivo.Com)"))
        assertTrue("camila" to "besame" in keys("Camila", "03.  Besame "))
        assertTrue("metallica" to "enter sandman" in keys("Metallica", "Track 01 - Enter Sandman [www.musica.mx]"))
        assertTrue("soda stereo" to "persiana americana" in keys("Soda Stereo", "(07) Persiana Americana"))
    }

    @Test
    fun `the artist written in the title counts`() {
        assertTrue("soda stereo" to "de musica ligera" in keys("<unknown>", "Soda_Stereo_-_De_Musica_Ligera"))
        assertTrue("mana" to "oye mi amor" in keys("Desconocido", "Maná - Oye Mi Amor (Video Oficial)"))
        assertTrue("camila" to "todo cambio" in keys("Camila", "Camila - Todo Cambió"))
    }

    @Test
    fun `youtube channel names lose vevo and topic`() {
        assertTrue("soda stereo" to "de musica ligera" in keys("SodaStereoVEVO", "De Música Ligera (Official Video)"))
        assertTrue("camila" to "mientes" in keys("Camila - Topic", "Mientes"))
    }

    /** Casos reales de la biblioteca del dueño (29/11). */
    @Test
    fun `download sites, copies, feat and by are cleaned`() {
        assertTrue("ed sheeran" to "shape on you" in keys("<unknown>", "ed_sheeran_shape_on_you_(vmuzice.com)_1"))
        assertTrue("dnce" to "kissing strangers" in keys("<unknown>", "DNCE - Kissing Strangers (Audio) ft. Nicki Minaj"))
        assertTrue("cliff richard" to "devil woman" in keys("<unknown>", "Devil Woman by Cliff Richard (Lyrics)_1"))
        assertTrue("panic at the disco" to "la devotee" in keys("<unknown>", "Panic! At The Disco - LA Devotee (Lyrics Video) HD"))
        assertTrue("kenshi yonezu" to "iris out" in keys("Kenshi Yonezu  米津玄師", "IRIS OUT"))
        assertTrue("caro emerald" to "tangled up" in keys("Caro Emerald", "Tangled Up (128  kbps)_1"))
        assertEquals("Amarte Te Dejo", SongNames.cleanTitle("y2mate.com - Amarte Te Dejo"))
        assertEquals("amarte te dejo", IaKeys.clave(SongNames.cleanTitle("y2mate_amarte_te_dejo")))
        assertEquals("carlos rivera quedarme aqui", SongNames.cleanTitle("carlos-rivera-quedarme-aqui-video-oficial_1").lowercase())
    }

    @Test
    fun `youtube ids written in the name are found, plain words are not`() {
        assertEquals(listOf("bFgkUKvlcXs"), SongNames.youtubeIds("Classical Music to Cure Brain Rot [bFgkUKvlcXs]"))
        assertEquals(listOf("TtXMeMR81q4"), SongNames.youtubeIds("Electro_Swing_Peggy_Suave_-_Posin_TtXMeMR81q4_1"))
        assertEquals(emptyList<String>(), SongNames.youtubeIds("ed_sheeran_shape_on_you"))
    }

    @Test
    fun `the original goes first and titles that are numbers stay`() {
        assertEquals("Camila" to "Mientes", SongNames.variants("Camila", "Mientes").first())
        assertEquals("1979", SongNames.cleanTitle("1979"))
        assertEquals("22", SongNames.cleanTitle("22"))
        assertEquals("", SongNames.cleanArtist("<unknown>"))
        assertEquals(emptyList<Pair<String, String>>(), SongNames.variants("", ""))
    }
}

/** "Descubre con IA": las vecinas en el mapa y qué se queda de ellas. */
class IaDiscoveryTest {
    private fun map(vararg rows: ByteArray): SongMap {
        val dim = rows.first().size
        val buffer = ByteBuffer.allocate(8 + 12 + rows.size * 4 + rows.size * dim).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("SURCOIA1".toByteArray()).putInt(1).putInt(rows.size).putInt(dim)
        repeat(rows.size) { buffer.putFloat(1f) }
        rows.forEach { buffer.put(it) }
        return SongMap(buffer)
    }

    @Test
    fun `the nearest rows point the same way, whatever their size`() {
        val songs = map(byteArrayOf(10, 0), byteArrayOf(0, 10), byteArrayOf(100, 5), byteArrayOf(-10, 0), byteArrayOf(7, 7))
        assertEquals(listOf(2, 4), songs.nearest(floatArrayOf(1f, 0f), limit = 2, skip = setOf(0)))
        assertEquals(listOf(0, 2, 4), songs.nearest(floatArrayOf(1f, 0f), limit = 3, skip = emptySet()))
        assertEquals(emptyList<Int>(), songs.nearest(floatArrayOf(0f, 0f), limit = 3, skip = emptySet()))
    }

    @Test
    fun `discoveries skip ai music, artists you already hear and more than two per artist`() {
        val history = listOf(IaPlay(testTrack(1, artist = "Soda Stereo"), 0, 0))
        val songs = listOf(
            IaSong(1, "Soda Stereo", "Persiana Americana", "a", aiMade = false),
            IaSong(2, "La Ley", "Mentira", "b", aiMade = false),
            IaSong(3, "La Ley", "El Duelo", "c", aiMade = false),
            IaSong(4, "La Ley feat. Ivette", "Cielo Market", "d", aiMade = false),
            IaSong(5, "Bot Musical", "Lluvia", "e", aiMade = false),
            IaSong(6, "Otro", "Generada", "f", aiMade = true),
            IaSong(7, "Jaguares", "Te Lo Pido Por Favor", "g", aiMade = false),
        )
        val picked = IaDiscovery.pick(songs, history, aiArtists = setOf("bot musical"), limit = 10)
        assertEquals(listOf(2, 3, 7), picked.map { it.row })
    }
}

/** Descifrar el nombre real con lo que devuelve internet (casos de la biblioteca del dueño, 29/11). */
class SongMatchTest {
    private fun yt(id: String, title: String, artist: String, seconds: Long) =
        RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = seconds * 1_000)

    @Test
    fun `a typo in the file name is accepted when the length matches`() {
        val results = listOf(
            yt("cover", "Shape of You (Cover)", "Canal Cualquiera", 201),
            yt("JGwWNGJdvx8", "Ed Sheeran - Shape of You (Official Music Video)", "Ed Sheeran", 263),
        )
        val found = SongMatch.best("<unknown>", "ed_sheeran_shape_on_you_(vmuzice.com)_1", 263_500, results)
        assertEquals("Ed Sheeran", found?.artist)
        assertEquals("Shape of You", found?.title)
        assertEquals("JGwWNGJdvx8", found?.youtubeId)
    }

    @Test
    fun `a title without artist is accepted when it is complete and lasts the same`() {
        val results = listOf(yt("a1", "Everything In Its Right Place", "Radiohead", 251))
        assertEquals("Radiohead", SongMatch.best("<unknown>", "Everything In Its Right Place (1)", 251_000, results)?.artist)
        assertNull("si dura otra cosa, no", SongMatch.best("<unknown>", "Everything In Its Right Place", 120_000, results))
    }

    @Test
    fun `a cover from another channel is not taken as the song`() {
        val results = listOf(yt("c1", "Misery (Cover)", "Fulano Covers", 215))
        assertNull(SongMatch.best("<unknown>", "Maroon 5 - Misery (Lyrics)", 216_000, results))
    }
}

/** Los que no se encontraban en la primera prueba en el teléfono (29/11). */
class SongMatchTypoTest {
    private fun yt(id: String, title: String, artist: String, seconds: Long) =
        RemoteTrack(TrackSource.YOUTUBE, id, title, artist, durationMs = seconds * 1_000)

    @Test
    fun `typos and split artist names still match`() {
        assertEquals("Pitbull", SongMatch.best("Pibull", "Fireball", 236_000, listOf(yt("p", "Fireball", "Pitbull", 236)))?.artist)
        assertEquals("Coldplay", SongMatch.best("Cold Play", "Clocks", 307_000, listOf(yt("c", "Clocks", "Coldplay", 307)))?.artist)
    }

    @Test
    fun `a one word title alone counts only when it lasts almost the same`() {
        val results = listOf(yt("w", "Whistle", "Flo Rida", 225))
        assertEquals("Flo Rida", SongMatch.best("<unknown>", "WHISTLE", 225_500, results)?.artist)
        assertEquals("el primero admite 5 s", "Flo Rida", SongMatch.best("<unknown>", "WHISTLE", 228_000, results)?.artist)
        assertNull(SongMatch.best("<unknown>", "WHISTLE", 231_000, results))
        val second = listOf(yt("o", "Another Song", "Somebody", 100)) + results
        assertNull("los demás, 1.5 s", SongMatch.best("<unknown>", "WHISTLE", 228_000, second))
    }

    @Test
    fun `karaokes, similar titles and covers of others are rejected`() {
        val karaoke = listOf(yt("k", "Whistle", "Karaoke Hits", 225))
        assertNull(SongMatch.best("<unknown>", "WHISTLE", 225_000, karaoke))
        assertNull(SongMatch.best("<unknown>", "JEALOUS", 200_000, listOf(yt("j", "Jealousy", "Somebody", 200))))
        assertNull(SongMatch.best("<unknown>", "Misery cover", 215_000, listOf(yt("m", "Misery", "Maroon 5", 215))))
    }

    @Test
    fun `quoted japanese titles and more download sites are cleaned`() {
        val keys = SongNames.variants("ZUTOMAYO", "ずっと真夜中でいいのに。『ヒューマノイド』MV").map { it.second }
        assertTrue("ヒューマノイド" in keys)
        val heyBaby = SongNames.cleanTitle("Natural_Pro-Pitbull_Feat_T-Pain_-_Hey_Baby_-_Hey_Baby_(mp3flow.audio)")
        assertTrue(heyBaby, heyBaby.endsWith("Hey Baby") && "mp3flow" !in heyBaby && "(" !in heyBaby)
        assertEquals("TiK ToK - Kesha", SongNames.cleanTitle("TiK ToK - Ke\$ha_(mp3flow.audio)"))
        assertEquals("Mad", SongNames.cleanTitle("Mad"))
    }
}
