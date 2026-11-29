package dev.angel.sonora.engine.streaming.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeCommonTest {

    @Test
    fun `guests that only come in the title are added to the artist`() {
        assertEquals("The Weeknd feat. Daft Punk", YouTubeCommon.creditedArtist("The Weeknd - Topic", "Starboy (feat. Daft Punk)"))
        assertEquals(
            "The Weeknd feat. Ariana Grande",
            YouTubeCommon.creditedArtist("The Weeknd", "Save Your Tears (with Ariana Grande) (Remix)"),
        )
        assertEquals("Jessie J feat. B.o.B", YouTubeCommon.creditedArtist("Jessie J", "Jessie J - Price Tag ft. B.o.B"))
        assertEquals(
            "Robin Thicke feat. T.I., Pharrell",
            YouTubeCommon.creditedArtist("Robin Thicke", "Robin Thicke - Blurred Lines ft. T.I., Pharrell"),
        )
        assertEquals("Bad Bunny feat. Jhay Cortez", YouTubeCommon.creditedArtist("Bad Bunny", "Dákiti [ft. Jhay Cortez]"))
    }

    @Test
    fun `nothing changes without guests, with guests already in the artist or with things that are not people`() {
        assertEquals("Dua Lipa", YouTubeCommon.creditedArtist("Dua Lipa", "New Rules"))
        assertEquals(
            "Lady Gaga, Bruno Mars",
            YouTubeCommon.creditedArtist("Lady Gaga, Bruno Mars", "Die With A Smile (feat. Bruno Mars)"),
        )
        assertEquals("Adele", YouTubeCommon.creditedArtist("Adele", "Hello (with lyrics)"))
        assertEquals("Shakira", YouTubeCommon.creditedArtist("Shakira", "Hips Don't Lie (con letra)"))
        assertEquals("", YouTubeCommon.creditedArtist("", "Starboy (feat. Daft Punk)"))
    }

    @Test
    fun `a channel that uploads other people's music gives the artist from the title`() {
        assertEquals("PSYQUI", YouTubeCommon.creditedArtist("Ryuu Music", "PSYQUI - Vital Error"))
        assertEquals("Mihka! X The End", YouTubeCommon.creditedArtist("Daily Earfood", "Mihka! X The End - Lights"))
        assertEquals(
            "Lady Gaga, Bruno Mars",
            YouTubeCommon.creditedArtist("LandsXScapes", "Lady Gaga, Bruno Mars - Die With A Smile (Lyrics)"),
        )
        // El canal es el artista: no cambia.
        assertEquals("Olly Murs feat. Flo Rida", YouTubeCommon.creditedArtist("OllyMursVEVO", "Olly Murs - Troublemaker ft. Flo Rida"))
        assertEquals("Dua Lipa", YouTubeCommon.creditedArtist("Dua Lipa - Topic", "Levitating - Remix"))
        assertEquals("Dua Lipa", YouTubeCommon.creditedArtist("Dua Lipa", "Levitating - Dua Lipa"))
    }
}
