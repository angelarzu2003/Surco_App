package dev.angel.sonora.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun `only a higher version is news`() {
        assertTrue(GitHubUpdateNotice.isNewer("1.3.0", "1.2.1"))
        assertTrue(GitHubUpdateNotice.isNewer("1.10.0", "1.9.9"))
        assertTrue(GitHubUpdateNotice.isNewer("2.0", "1.9.9-exp"))
        assertFalse(GitHubUpdateNotice.isNewer("1.2.1", "1.2.1"))
        assertFalse(GitHubUpdateNotice.isNewer("1.2.0", "1.2.1-exp"))
    }
}
