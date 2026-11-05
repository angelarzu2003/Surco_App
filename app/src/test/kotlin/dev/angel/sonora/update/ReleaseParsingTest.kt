package dev.angel.sonora.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `the APK linked in the notes of our own repository is found`() {
        val link = "https://github.com/angelarzu2003/sonora-releases/releases/download/v1.8.3-instalar/Sonora-1.8.3.apk"
        val notes = "Novedades.\n\n**Descargar:** [Sonora-1.8.3.apk]($link)"
        assertEquals(link, GitHubUpdateNotice.parseRelease(release("v1.8.3", notes)).apkUrl)
    }

    @Test
    fun `a link to another repository is not taken as the update`() {
        val notes = "[Sonora.apk](https://github.com/otro/sonora-releases/releases/download/v9/Sonora.apk)"
        assertNull(GitHubUpdateNotice.parseRelease(release("v9", notes)).apkUrl)
    }

    @Test
    fun `without markers the release is for everyone and optional`() {
        val update = GitHubUpdateNotice.parseRelease(release("v9.0.0", "Novedades"))
        assertEquals(100, update.rolloutPercent)
        assertFalse(update.required)
    }

    @Test
    fun `the rollout marker limits which phones see the release`() {
        assertEquals(10, GitHubUpdateNotice.parseRelease(release("v9.0.0", "Hola\n<!-- rollout: 10 -->")).rolloutPercent)
        assertEquals(100, GitHubUpdateNotice.parseRelease(release("v9.0.0", "<!-- rollout: 500 -->")).rolloutPercent)
    }

    @Test
    fun `a minimum newer than the installed version makes the update required`() {
        assertTrue(GitHubUpdateNotice.parseRelease(release("v99.0.0", "<!-- minima: 98.0.0 -->")).required)
        assertFalse(GitHubUpdateNotice.parseRelease(release("v99.0.0", "<!-- minima: 1.0.0 -->")).required)
    }

    private fun release(tag: String, notes: String): String = org.json.JSONObject(
        mapOf("tag_name" to tag, "html_url" to "https://x", "body" to notes, "assets" to org.json.JSONArray()),
    ).toString()

    @Test
    fun `a release without an APK only opens its page`() {
        assertNull(GitHubUpdateNotice.parseRelease("""{"tag_name": "v2.0", "html_url": "https://x", "assets": []}""").apkUrl)
    }
}
