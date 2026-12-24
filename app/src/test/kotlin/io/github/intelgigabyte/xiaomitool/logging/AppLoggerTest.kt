package io.github.intelgigabyte.xiaomitool.logging

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLoggerTest {
    @Test
    fun redactsTokensAndPasswords() {
        val fakePat = "ghp" + "_" + "0".repeat(24)
        val sample = "Auth failed token=superSecret123 $fakePat"
        val redacted = AppLogger.redactSensitive(sample)
        assertFalse(redacted.contains("superSecret123"))
        assertFalse(redacted.contains(fakePat))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
