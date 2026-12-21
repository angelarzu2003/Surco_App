package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkUrlsTest {

    @Test
    fun `a youtube video thumbnail tries the hd sizes first and keeps the original last`() {
        val original = "https://i.ytimg.com/vi/aY3GDkQrXso/hqdefault.jpg?sqp=-oaymwEj&rs=AOn4CLB"
        assertEquals(
            listOf(
                "https://i.ytimg.com/vi/aY3GDkQrXso/hq720.jpg",
                "https://i.ytimg.com/vi/aY3GDkQrXso/maxresdefault.jpg",
                "https://i.ytimg.com/vi/aY3GDkQrXso/sddefault.jpg",
                "https://i.ytimg.com/vi/aY3GDkQrXso/hqdefault.jpg",
                original,
            ),
            ArtworkUrls.candidates(original),
        )
        // Para la notificación: la HD que casi siempre existe.
        assertEquals("https://i.ytimg.com/vi/aY3GDkQrXso/hq720.jpg", ArtworkUrls.best(original))
    }

    @Test
    fun `webp thumbnails and other ytimg hosts are recognized too`() {
        assertEquals(
            "https://i.ytimg.com/vi/B36SwswR2wU/hq720.jpg",
            ArtworkUrls.candidates("https://i9.ytimg.com/vi_webp/B36SwswR2wU/mqdefault.webp").first(),
        )
    }

    @Test
    fun `youtube music covers ask for 1200 px in both size styles`() {
        val wide = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", ArtworkUrls.candidates(wide).first())
        val square = "https://yt3.ggpht.com/xyz=s88-c-k-c0x00ffffff-no-rj"
        assertEquals("https://yt3.ggpht.com/xyz=w1200-h1200-c-k-c0x00ffffff-no-rj", ArtworkUrls.candidates(square).first())
        assertEquals(wide, ArtworkUrls.candidates(wide).last())
    }

    @Test
    fun `audius covers use the 1000 px file`() {
        val url = "https://creatornode.audius.co/content/QmAbc/480x480.jpg"
        assertEquals("https://creatornode.audius.co/content/QmAbc/1000x1000.jpg", ArtworkUrls.candidates(url).first())
    }

    @Test
    fun `audius covers on a third party node fall back to the main node`() {
        val url = "https://audius-creator-16.theblueprint.xyz/content/baeaaaiqsedkd/480x480.jpg"
        assertEquals(
            listOf(
                "https://audius-creator-16.theblueprint.xyz/content/baeaaaiqsedkd/1000x1000.jpg",
                "https://creatornode.audius.co/content/baeaaaiqsedkd/1000x1000.jpg",
                url,
            ),
            ArtworkUrls.candidates(url),
        )
    }

    @Test
    fun `local and unknown artwork is left alone`() {
        assertEquals(
            listOf("content://media/external/audio/albumart/12"),
            ArtworkUrls.candidates("content://media/external/audio/albumart/12"),
        )
        assertEquals(listOf("https://example.com/cover.png"), ArtworkUrls.candidates("https://example.com/cover.png"))
        assertTrue(ArtworkUrls.candidates(null).isEmpty())
        assertEquals("content://x", ArtworkUrls.best("content://x"))
    }
}
