package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun `a small cover asks for a small file and a big one keeps the hd`() {
        val google = "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj"
        assertEquals("https://lh3.googleusercontent.com/abc=w240-h240-l90-rj", ArtworkUrls.sized(google, 137))
        assertEquals("https://lh3.googleusercontent.com/abc=w544-h544-l90-rj", ArtworkUrls.sized(google, 300))
        assertNull(ArtworkUrls.sized(google, 900))
        val video = "https://i.ytimg.com/vi/aY3GDkQrXso/hq720.jpg"
        assertEquals("https://i.ytimg.com/vi/aY3GDkQrXso/mqdefault.jpg", ArtworkUrls.sized(video, 180))
        assertNull(ArtworkUrls.sized(video, 181))
        val audius = "https://creatornode.audius.co/content/QmAbc/1000x1000.jpg"
        assertEquals("https://creatornode.audius.co/content/QmAbc/150x150.jpg", ArtworkUrls.sized(audius, 137))
        assertEquals("https://creatornode.audius.co/content/QmAbc/480x480.jpg", ArtworkUrls.sized(audius, 200))
    }

    @Test
    fun `sizing never enlarges nor touches other artwork`() {
        assertNull(ArtworkUrls.sized("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 200))
        assertNull(ArtworkUrls.sized("https://i.ytimg.com/vi/aY3GDkQrXso/hqdefault.jpg", 100))
        assertNull(ArtworkUrls.sized("content://media/external/audio/albumart/12", 100))
        assertNull(ArtworkUrls.sized("https://lh3.googleusercontent.com/abc=w1200-h1200", 0))
    }

    @Test
    fun `every size of a cover has the same key`() {
        listOf(
            "https://i.ytimg.com/vi/aY3GDkQrXso/hqdefault.jpg?sqp=-oaymwEj",
            "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj",
            "https://audius-creator-16.theblueprint.xyz/content/QmAbc/480x480.jpg",
            "https://example.com/cover.png",
        ).forEach { url ->
            val key = ArtworkUrls.key(url)
            assertTrue(key != null)
            ArtworkUrls.candidates(url).forEach { candidate ->
                assertEquals(key, ArtworkUrls.key(candidate))
                ArtworkUrls.sized(candidate, 137)?.let { assertEquals(key, ArtworkUrls.key(it)) }
            }
        }
        assertNull(ArtworkUrls.key("content://media/external/audio/albumart/12"))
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
