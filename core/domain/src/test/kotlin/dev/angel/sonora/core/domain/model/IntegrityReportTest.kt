package dev.angel.sonora.core.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrityReportTest {
    private fun report(signature: SignatureState, cert: String = "ab12", rooted: Boolean = false, debugged: Boolean = false) =
        IntegrityReport(signature, rooted = rooted, hooked = false, certSha256 = cert, debugged = debugged)

    @Test
    fun `a modified copy or the production app under a debugger does not open`() {
        assertTrue(report(SignatureState.MISMATCH).blocked)
        assertTrue(report(SignatureState.VERIFIED, debugged = true).blocked)
        assertFalse(report(SignatureState.VERIFIED).blocked)
        assertFalse(report(SignatureState.NOT_CONFIGURED).blocked)
    }

    @Test
    fun `root never blocks and an unreadable signature does not lock out the original`() {
        assertFalse(report(SignatureState.VERIFIED, rooted = true).blocked)
        assertFalse(report(SignatureState.VERIFIED, rooted = true).credentialsAllowed)
        assertFalse(report(SignatureState.MISMATCH, cert = "").blocked)
    }
}
