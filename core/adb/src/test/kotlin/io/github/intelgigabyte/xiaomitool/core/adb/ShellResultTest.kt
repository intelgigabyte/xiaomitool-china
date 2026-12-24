package io.github.intelgigabyte.xiaomitool.core.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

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
    fun parsesMarkedShellExitCodeCleanly() {
        val raw = "uid=2000(shell) gid=2000(shell)\r\n__XT_EC__:0\r\n"
        val parsed = ShellResult.parseMarkedOutput("id", raw)
        assertTrue(parsed.isSuccess)
        assertEquals(0, parsed.exitCode)
        assertEquals("uid=2000(shell) gid=2000(shell)", parsed.stdout)
    }

    @Test
    fun parsesNonZeroExitCodeWithSecurityException() {
        val raw = "java.lang.SecurityException: Permission denial: neither user 2000 nor current process\n__XT_EC__:255\n"
        val parsed = ShellResult.parseMarkedOutput("pm grant foo bar", raw)
        assertFalse(parsed.isSuccess)
        assertEquals(255, parsed.exitCode)
        assertTrue(parsed.isXiaomiSecuritySettingsBlocked)
    }

    @Test
    fun adbNetworkUtilsNormalizesIpv6ScopeAndRecognizesLoopback() {
        assertEquals("fe80::1a2b:3c4d", AdbNetworkUtils.normalizeHost("fe80::1a2b:3c4d%wlan0"))
        assertEquals("192.168.1.25", AdbNetworkUtils.normalizeHost("192.168.1.25"))
        assertTrue(AdbNetworkUtils.isOwnDeviceAddress(InetAddress.getByName("127.0.0.1")))
    }
}
