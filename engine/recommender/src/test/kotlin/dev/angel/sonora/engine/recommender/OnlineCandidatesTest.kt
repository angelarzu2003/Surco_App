package dev.angel.sonora.engine.recommender

import dev.angel.sonora.core.domain.config.RecommenderConfig
import dev.angel.sonora.core.domain.model.RecommendationReason
import dev.angel.sonora.core.testing.testTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineCandidatesTest {

    @Test
    fun `the same song is recognized despite decorations, accents and channel names`() {
        val base = SongIdentity.key("De música ligera", "Soda Stereo")
        assertEquals(base, SongIdentity.key("Soda Stereo - De Música Ligera (Official Video)", "Soda Stereo"))
        assertEquals(base, SongIdentity.key("De Musica Ligera [Remastered]", "Soda Stereo VEVO"))
        assertEquals(base, SongIdentity.key("DE MÚSICA LIGERA", "Soda Stereo - Topic"))
        assertEquals(base, SongIdentity.key("De música ligera feat. Alguien", "Soda Stereo"))
    }

    @Test
    fun `different songs stay different`() {
        val base = SongIdentity.key("De música ligera", "Soda Stereo")
        assertTrue(base != SongIdentity.key("Persiana americana", "Soda Stereo"))
        assertTrue(base != SongIdentity.key("De música ligera", "Otra Banda"))
    }

    @Test
    fun `collaborators count on their own and keep the whole name`() {
        assertEquals(setOf("a", "b", "c", "a b feat c"), SongIdentity.artists("A, B feat. C"))
        assertTrue("tyler the creator" in SongIdentity.artists("Tyler, The Creator"))
    }

    @Test
    fun `the phone recognizes a song it already has`() {
        val phone = PhoneLibrary(listOf(testTrack(1, title = "Persiana americana", artist = "Soda Stereo")))
        assertTrue(phone.contains("Soda Stereo - Persiana Americana (Live)", "Soda Stereo"))
        assertTrue(phone.contains("Persiana Americana", "Soda Stereo, Cerati"))
        assertFalse(phone.contains("Persiana Americana", "Otra Banda"))
        assertFalse(phone.contains("Otra canción", "Soda Stereo"))
    }

    @Test
    fun `music made with ai is not recommended, artists called ai still are`() {
        listOf(
            "Bad Bunny - Tití Me Preguntó (AI Cover)" to "",
            "Canción de amor hecha con IA" to "",
            "Frank Sinatra sings Bohemian Rhapsody | AI Version" to "",
            "Midnight Drive [AI]" to "Synthwave Dreams",
            "Corazón" to "Suno",
            "Lost in Tokyo" to "Udio Music",
            "La canción perfecta creada con inteligencia artificial" to "",
            "Late Night Lofi (AI generated)" to "",
            // Canales con el nombre de usuario automático de YouTube (canciones en serie hechas con IA).
            "Where the Quiet Lands" to "sunilsarveya9906bg9",
            "Midnight Rain" to "user48213",
        ).forEach { (title, artist) -> assertFalse(title, Recommendable.soundsLikeMusic(title, artist)) }
        listOf(
            "Story" to "AI",
            "Planetarium" to "Ai Otsuka",
            "Aitai" to "Kana Nishino",
            "Saturday Night (feat. AI)" to "Kimura",
            "Audio" to "LSD",
            "Mia" to "Bad Bunny",
            "All the Small Things" to "blink-182",
            "Strobe" to "deadmau5",
            "In Too Deep" to "Sum 41",
            "Lose Control" to "Missy Elliott",
        ).forEach { (title, artist) -> assertTrue(title, Recommendable.soundsLikeMusic(title, artist)) }
    }

    @Test
    fun `only real songs of a reasonable length are recommendable`() {
        val config = RecommenderConfig()
        assertTrue(Recommendable.allows("Canción", 200_000, config))
        assertTrue("sin duración conocida", Recommendable.allows("Canción", 0, config))
        assertFalse(Recommendable.allows("Avance", 20_000, config))
        assertFalse(Recommendable.allows("Mix", 3_600_000, config))
        assertFalse(Recommendable.allows("Éxitos - Álbum Completo", 200_000, config))
        // Pódcasts y audios hablados de duración de canción (se colaban en Selecciones rápidas).
        assertFalse(Recommendable.allows("Episodio 45: hablamos de todo", 420_000, config))
        assertFalse(Recommendable.allows("La Cotorrisa - EP 120", 540_000, config, "La Cotorrisa"))
        assertFalse(Recommendable.allows("Lo mejor de la semana", 300_000, config, "Nopal Podcast"))
        assertFalse(Recommendable.allows("Historia del rock | Análisis", 480_000, config))
        assertFalse(Recommendable.allows("Sonidos para dormir", 540_000, config))
        assertFalse(Recommendable.allows("IS CASH DISAPPEARING IN MEXICO? The new law", 295_000, config, "El Heraldo de México"))
        assertTrue(Recommendable.allows("The Power of Love", 230_000, config, "Huey Lewis and the News"))
        // Las canciones siguen pasando, aunque lleven palabras parecidas.
        assertTrue(Recommendable.allows("Historia de un Amor", 200_000, config))
        assertTrue(Recommendable.allows("Good News", 342_000, config, "Mac Miller"))
        assertTrue(Recommendable.allows("How to Save a Life", 262_000, config, "The Fray"))
        assertTrue(Recommendable.allows("Lluvia", 230_000, config, "Eddie Santiago"))
        assertFalse(Recommendable.allows("Canción (Karaoke)", 200_000, config))
    }

    @Test
    fun `interviews, reactions and tv shows are not recommended even with a song length`() {
        val config = RecommenderConfig()
        assertFalse(Recommendable.allows("El Estepario Siberiano Hears Nine Inch Nails For The First Time", 280_000, config))
        assertFalse(
            Recommendable.allows(
                "Jack Antonoff Talks Co-Producing Sabrina Carpenter's Album",
                520_000,
                config,
                "The Tonight Show Starring Jimmy Fallon",
            ),
        )
        assertFalse(Recommendable.allows("The most insane FAKE musician I've ever seen.", 300_000, config, "Danny Sapko"))
        assertFalse("12 minutos", Recommendable.allows("Sesión en vivo", 755_000, config))
        assertTrue("canciones que se parecen a esas palabras", Recommendable.allows("Talk Too Much", 200_000, config, "COIN"))
        assertTrue(Recommendable.allows("How To Save A Life", 262_000, config, "The Fray"))
        assertTrue(Recommendable.allows("Good News", 342_000, config, "Mac Miller"))
        assertTrue(Recommendable.allows("Why Don't You Get A Job", 173_000, config, "The Offspring"))
        assertTrue(Recommendable.allows("I Write Sins Not Tragedies", 188_000, config, "Panic! At The Disco"))
    }

    @Test
    fun `commercials and business ads are not recommended but record labels are`() {
        val config = RecommenderConfig()
        assertFalse(Recommendable.allows("Grand opening this weekend", 200_000, config, "cindys Florida LLC"))
        assertFalse(Recommendable.allows("cindys Florida LLC", 200_000, config, "Cindy"))
        assertFalse(Recommendable.allows("Comercial de TV 2026", 200_000, config, "Tienda Pérez S.A. de C.V."))
        assertFalse(Recommendable.allows("Anuncio Navidad", 200_000, config))
        assertFalse(Recommendable.allows("We are hiring", 200_000, config, "Smith & Sons Roofing, Inc."))
        // Un sello sigue siendo música aunque sea empresa.
        assertTrue(Recommendable.allows("Midnight Drive", 200_000, config, "Nightshift Records LLC"))
        assertTrue(Recommendable.allows("Tití Me Preguntó", 243_000, config, "Bad Bunny"))
        assertTrue(Recommendable.allows("Commercial (Official Music Video)", 200_000, config, "Kelsea Ballerini"))
    }

    @Test
    fun `an artist named like a legal form or a dj company is still music`() {
        val config = RecommenderConfig()
        // Del historial del dueño: un artista que se llama "LLC" y un DJ con empresa.
        assertTrue(Recommendable.allows("Not Yesterday (feat. Luna)", 237_000, config, "LLC"))
        assertTrue(Recommendable.allows("FUCK VTUBERS (VTUBE DISS)", 166_000, config, "DJ_AFTERBURNZ LLC"))
        assertTrue(Recommendable.allows("Night Set", 200_000, config, "DJ Snake Inc"))
        // El anuncio que se coló sigue fuera.
        assertFalse(Recommendable.allows("Cindys Florida LLC Formations", 120_000, config, "Cindys Florida LLC Formations"))
        assertFalse(Recommendable.allows("Grand opening", 120_000, config, "Inc"))
    }

    @Test
    fun `fusion rewards what several lists agree on and merges sources`() {
        val shared = testTrack(1, title = "Compartida", artist = "A")
        val sameInOtherSource = testTrack(2, title = "A - Compartida (Audio)", artist = "A")
        val lone = testTrack(3, title = "Sola", artist = "B")
        val fused = CandidateFusion.fuse(
            listOf(
                SeedList(RecommendationReason.Artist("B"), 1f, listOf(lone, shared)),
                SeedList(RecommendationReason.Artist("A"), 1f, listOf(sameInOtherSource)),
            ),
        )
        assertEquals(2, fused.size)
        assertEquals(1L, fused.first().track.id.value)
        assertEquals(1f, fused.first().evidence, 0f)
        assertTrue(fused[1].evidence < 1f)
        // El motivo es el de la lista que más aportó: ahí iba de primera.
        assertEquals(RecommendationReason.Artist("A"), fused.first().reason)
    }

    @Test
    fun `a list that weighs nothing adds nothing`() {
        val fused = CandidateFusion.fuse(listOf(SeedList(RecommendationReason.Popular, 0f, listOf(testTrack(1)))))
        assertTrue(fused.isEmpty())
    }
}
