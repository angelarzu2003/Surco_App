package dev.angel.sonora.engine.streaming.artwork

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nombres reales de archivos bajados de YouTube y de sitios de descarga. */
class SongNameParserTest {

    private fun firstQuery(title: String, artist: String = "") = SongNameParser.parse(title, artist).queries.first()

    @Test
    fun `download sites, video ids, underscores and video decorations are removed`() {
        assertEquals("caravan palace aftermath", firstQuery("y2mate.com - caravan_palace_aftermath_imCd-m32oAs"))
        assertEquals("ofenbach rock it", firstQuery("y2mate.com - ofenbach_rock_it_official_video_-qMnzO69fr8"))
        assertEquals("two feet love is a bitch", firstQuery("y2mate.com - two_feet_love_is_a_bitch__DjE4gbIVZk"))
        assertEquals("caravan palace comics", firstQuery("y2mate.com - caravan_palace_comics_album_version_w6Qn_JB9I_8"))
        assertEquals("Zero Imagine Dragons", firstQuery("Zero Imagine Dragons Lyrics Letra Español English Sub"))
        assertEquals("zoe via lactea", firstQuery("zoe_via_lactea_(vmuzice.com)"))
        assertEquals("Yeah Yeah Yeahs Sacrilege", firstQuery("Yeah Yeah Yeahs - Sacrilege (Audio)"))
        assertEquals("Lady Gaga Judas", firstQuery("Judas (Official Music Video)", "Lady Gaga"))
    }

    @Test
    fun `dashes and dots glued to words are spaces`() {
        assertEquals("Deat of bachelor", firstQuery("Deat-of.bachelor-"))
        assertEquals("imagine dragons believer", firstQuery("imagine.dragons-believer_"))
        assertEquals("Mambo No.5", firstQuery("Mambo No.5"))
    }

    @Test
    fun `the video id is kept to ask youtube, and normal words are not taken for one`() {
        assertEquals("imCd-m32oAs", SongNameParser.videoId("y2mate.com - caravan_palace_aftermath_imCd-m32oAs"))
        assertEquals("_DjE4gbIVZk", SongNameParser.videoId("y2mate.com - two_feet_love_is_a_bitch__DjE4gbIVZk"))
        assertEquals("dQw4w9WgXcQ", SongNameParser.videoId("Rick Astley - Never Gonna Give You Up [dQw4w9WgXcQ]"))
        assertNull(SongNameParser.videoId("something_wonderful"))
        assertNull(SongNameParser.videoId("Soda Stereo - Persiana Americana"))
    }

    @Test
    fun `japanese videos give the latin name, the quoted title and the artist after by`() {
        val zutomayo = SongNameParser.parse("ずっと真夜中でいいのに_『暗く黒く』MV（ZUTOMAYO - DARKEN）(MP3_320K)", "").queries
        assertEquals("ZUTOMAYO DARKEN", zutomayo[0])
        assertEquals("ずっと真夜中でいいのに 暗く黒く", zutomayo[1])

        assertEquals("MYTH & ROID JINGO JUNGLE", firstQuery("幼女戦記 OP - Youjo Senki Opening FULL - \"JINGO JUNGLE\" by MYTH & ROID"))
        val overlord = SongNameParser.parse("オーバーロードIII OP - Overlord Season 3 OP/Opening「FULL」 VORACITY by MYTH & ROID", "").queries
        assertTrue(overlord.toString(), "MYTH & ROID VORACITY" in overlord)
        assertEquals("いのちの食べ方 Eve", firstQuery("いのちの食べ方 - Eve MV(MP3_160K)_1"))
        assertEquals("就寝御礼", firstQuery("就寝御礼 (Original Mix)(MP3_320K)"))
    }

    @Test
    fun `messy names are told apart from clean ones even with tags`() {
        assertTrue(SongNameParser.looksMessy("Despacito (Official Video)", "Luis Fonsi"))
        assertTrue(SongNameParser.looksMessy("y2mate.com - caravan_palace_aftermath_imCd-m32oAs", ""))
        assertTrue(SongNameParser.looksMessy("Zedd - Candyman", "Zedd"))
        assertTrue(SongNameParser.looksMessy("Zero Lyrics Letra", "Imagine Dragons"))
        assertFalse(SongNameParser.looksMessy("Vía Láctea", "Zoé"))
        assertFalse(SongNameParser.looksMessy("Video Killed the Radio Star", "The Buggles"))
        assertFalse(SongNameParser.looksMessy("Lucky Boy (Outlines Remix)", "DJ Mehdi"))
    }

    @Test
    fun `a featured artist without brackets gets a search without it`() {
        val queries = SongNameParser.parse("y2mate.com - caravan_palace_ft_charles_x_about_you_lyricssub_espaol_EXU-i6IWtik", "").queries
        assertTrue(queries.toString(), "caravan palace about you" in queries)
    }

    @Test
    fun `words drop accents and split glued decorations, and decorations do not count as meaningful`() {
        assertEquals(listOf("living", "in", "the", "shadows", "sub", "esp"), SongNameParser.words("living_in_the_shadowssub_esp"))
        assertEquals(listOf("dont", "via", "lactea"), SongNameParser.words("Don't Vía Láctea"))
        val parsed = SongNameParser.parse("Zero Imagine Dragons Lyrics Letra Español English Sub", "")
        assertEquals(listOf("zero", "imagine", "dragons"), parsed.meaningful)
        assertFalse(parsed.queries.isEmpty())
    }
}
