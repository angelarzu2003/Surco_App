package dev.angel.sonora.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReleaseParsingTest {

    @Test
    fun `the release gives its version without the v and the attached APK`() {
        val json = """
            {"tag_name": "v1.7.0", "html_url": "https://github.com/x/sonora-releases/releases/tag/v1.7.0", "body": "Novedades",
             "assets": [{"name": "notas.txt", "browser_download_url": "https://x/notas.txt"},
                        {"name": "Sonora-1.7.0.apk", "browser_download_url": "https://x/Sonora-1.7.0.apk"}]}
        """.trimIndent()
        val update = GitHubUpdateNotice.parseRelease(json)
        assertEquals("1.7.0", update.version)
        assertEquals("Novedades", update.notes)
        assertEquals("https://x/Sonora-1.7.0.apk", update.apkUrl)
    }

    @Test
    fun `a release without an APK only opens its page`() {
        assertNull(GitHubUpdateNotice.parseRelease("""{"tag_name": "v2.0", "html_url": "https://x", "assets": []}""").apkUrl)
    }
}
