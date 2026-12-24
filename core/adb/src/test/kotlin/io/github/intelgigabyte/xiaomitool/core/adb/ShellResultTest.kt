package io.github.intelgigabyte.xiaomitool.core.adb

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellResultTest {
    @Test
    fun detectsXiaomiSecuritySettingsDenial() {
        val result = ShellResult(
            command = "pm grant com.google.android.projection.gearhead android.permission.WRITE_SECURE_SETTINGS",
            exitCode = 255,
            stdout = "",
            stderr = "SecurityException: Permission denial: writing to settings requires:android.permission.WRITE_SECURE_SETTINGS",
        )
        assertFalse(result.isSuccess)
        assertTrue(result.isXiaomiSecuritySettingsBlocked)
    }

    @Test
    fun normalSuccessIsNotFlagged() {
        val result = ShellResult(
            command = "id",
            exitCode = 0,
            stdout = "uid=2000(shell) gid=2000(shell)",
            stderr = "",
        )
        assertTrue(result.isSuccess)
        assertFalse(result.isXiaomiSecuritySettingsBlocked)
    }
}
