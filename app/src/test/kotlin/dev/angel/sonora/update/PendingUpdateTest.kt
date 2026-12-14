package dev.angel.sonora.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.repository.AppUpdate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PendingUpdateTest {

    private fun update(
        version: String,
        notes: String = "Surco $version\n\n• Algo de $version",
        rollout: Int = 100,
        required: Boolean = false,
    ) = AppUpdate(version, "https://x/$version", notes, "https://x/Sonora-$version.apk", rolloutPercent = rollout, required = required)

    @Test
    fun `with several versions skipped the newest is installed and the notes of all are shown, newest first`() {
        val pending = GitHubUpdateNotice.pending(listOf(update("2.0.21"), update("2.0.22"), update("2.0.14")), "2.0.14", bucket = 50)!!
        assertEquals("2.0.22", pending.version)
        assertEquals("https://x/Sonora-2.0.22.apk", pending.apkUrl)
        val dialog = UpdateNotes.forDialog(pending.notes)
        assertTrue(dialog.indexOf("Surco 2.0.22") < dialog.indexOf("Surco 2.0.21"))
        assertTrue("Algo de 2.0.21" in dialog)
        assertFalse("2.0.14" in dialog)
    }

    @Test
    fun `only one version newer keeps its notes as they are`() {
        val only = update("2.0.22")
        assertEquals(only, GitHubUpdateNotice.pending(listOf(only, update("2.0.21")), "2.0.21", bucket = 50))
    }

    @Test
    fun `nothing newer means nothing to offer`() {
        assertNull(GitHubUpdateNotice.pending(listOf(update("2.0.21")), "2.0.21", bucket = 0))
        assertNull(GitHubUpdateNotice.pending(emptyList(), "2.0.21", bucket = 0))
    }

    @Test
    fun `a newest version still rolling out to other phones falls back to the previous one`() {
        val pending = GitHubUpdateNotice.pending(listOf(update("2.0.22", rollout = 10), update("2.0.21")), "2.0.14", bucket = 50)!!
        assertEquals("2.0.21", pending.version)
        assertFalse("2.0.22" in pending.notes)
    }

    @Test
    fun `if any skipped version was required the update is required`() {
        val pending = GitHubUpdateNotice.pending(listOf(update("2.0.22"), update("2.0.21", required = true)), "2.0.14", bucket = 50)!!
        assertTrue(pending.required)
    }

    @Test
    fun `notes that do not name their version get it as a heading`() {
        val pending = GitHubUpdateNotice.pending(listOf(update("2.0.22"), update("2.0.21", notes = "• Sin título")), "2.0.14", 50)!!
        assertTrue("Surco 2.0.21\n\n• Sin título" in UpdateNotes.forDialog(pending.notes))
    }

    @Test
    fun `the list keeps the versions and skips the APK holders and drafts`() {
        fun release(tag: String, prerelease: Boolean = false, draft: Boolean = false) = JSONObject(
            mapOf("tag_name" to tag, "html_url" to "https://x", "body" to "", "prerelease" to prerelease, "draft" to draft),
        )
        val json = JSONArray(listOf(release("v2.0.22"), release("v2.0.22-instalar", prerelease = true), release("v2.0.23", draft = true)))
        assertEquals(listOf("2.0.22"), GitHubUpdateNotice.parseReleases(json.toString()).map { it.version })
    }

    @Test
    fun `a version on the second page of the list is also offered`() {
        fun release(tag: String) = JSONObject(mapOf("tag_name" to tag, "html_url" to "https://x", "body" to ""))
        val first = JSONArray(listOf(release("v2.0.94"))).toString()
        val second = JSONArray(listOf(release("v2.0.95"))).toString()
        val releases = GitHubUpdateNotice.parseReleases(listOf(first, second))
        assertEquals("2.0.95", GitHubUpdateNotice.pending(releases, "2.0.94", bucket = 50)?.version)
    }

    @Test
    fun `later hides the dialog only while the app stays open, and the Home button brings it back`() {
        PostponedUpdate.postpone("2.0.22")
        assertTrue(PostponedUpdate.isPostponed("2.0.22"))
        assertFalse(PostponedUpdate.isPostponed("2.0.23"))
        PostponedUpdate.clear()
        assertFalse(PostponedUpdate.isPostponed("2.0.22"))
    }
}
