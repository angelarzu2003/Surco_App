package dev.angel.sonora.update

import dev.angel.sonora.update.ApkTrust.Identity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkTrustTest {

    private val installed = Identity("dev.angel.sonora", 171, setOf("firma"))

    @Test
    fun `the same app, newer and with the same signature, is trusted`() {
        assertNull(ApkTrust.problem(installed, Identity("dev.angel.sonora", 180, setOf("firma"))))
    }

    @Test
    fun `another signature, another app, an older version or a broken file are rejected`() {
        assertEquals("La firma no coincide", ApkTrust.problem(installed, Identity("dev.angel.sonora", 180, setOf("otra"))))
        assertNotNull(ApkTrust.problem(installed, Identity("com.otra.app", 180, setOf("firma"))))
        assertNotNull(ApkTrust.problem(installed, Identity("dev.angel.sonora", 171, setOf("firma"))))
        assertNotNull(ApkTrust.problem(installed, null))
    }

    @Test
    fun `when an old Android cannot read the signers, the system installer decides`() {
        assertNull(ApkTrust.problem(installed, Identity("dev.angel.sonora", 180, null)))
    }

    @Test
    fun `a slow connection does not cut the update download`() {
        val base = okhttp3.OkHttpClient.Builder().callTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build()
        val download = GitHubUpdateNotice.withoutTotalLimit(base)
        assertEquals("sin límite total", 0, download.callTimeoutMillis)
        assertEquals("solo si deja de llegar", 30_000, download.readTimeoutMillis)
    }

    @Test
    fun `only files attached to our own releases are installed`() {
        assertTrue(
            GitHubUpdateNotice.isOfficialApk("https://github.com/angelarzu2003/sonora-releases/releases/download/v1.8.0/Sonora-1.8.0.apk"),
        )
        assertFalse(GitHubUpdateNotice.isOfficialApk("https://github.com/otro/sonora-releases/releases/download/v9/Sonora.apk"))
        assertFalse(GitHubUpdateNotice.isOfficialApk("https://malo.example/Sonora.apk"))
    }
}
