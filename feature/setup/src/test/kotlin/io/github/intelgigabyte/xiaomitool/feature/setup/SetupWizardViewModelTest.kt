package io.github.intelgigabyte.xiaomitool.feature.setup

import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupWizardViewModelTest {
    @Test
    fun controlCenterStateDefaultsSafelyOnJvm() {
        val state = ControlCenterUiState()
        assertFalse(state.isAdbConnected)
        assertFalse(state.hasVerifiedReport)
        assertFalse(state.isNativeGmsActive)
        assertFalse(state.isAndroidAutoInstalled)
        assertFalse(state.localReadiness.allCoreTogglesReady)

        val ready = state.copy(
            adbState = AdbConnectionState.Connected("192.168.1.25", 41235, 2000, "uid=2000(shell)"),
            localReadiness = LocalReadiness(
                localWifiIp = "192.168.1.25",
                wifiConnected = true,
                devOptionsEnabled = true,
                usbDebuggingEnabled = true,
                wirelessDebuggingEnabled = true,
                gmsEnabledLocally = true,
                playStoreEnabledLocally = true,
                androidAutoInstalled = true,
            ),
        )
        assertTrue(ready.isAdbConnected)
        assertTrue(ready.isNativeGmsActive)
        assertTrue(ready.isAndroidAutoInstalled)
        assertTrue(ready.localReadiness.allCoreTogglesReady)
    }

    @Test
    fun batchActionReportSeparatesRequiredFromSystemRestrictedProbes() {
        val report = BatchActionReport(
            results = listOf(
                CommandItemResult("Enable GMS", "pm enable com.google.android.gms", CommandItemStatus.SUCCESS, "OK"),
                CommandItemResult("Probe Role", "cmd role add-role-holder ...", CommandItemStatus.SYSTEM_RESTRICTED, "systemOnly"),
            ),
            requiresSecuritySettings = false,
        )
        assertEquals(1, report.successCount)
        assertEquals(1, report.restrictedCount)
        assertEquals(0, report.failedCount)
        assertEquals(1, report.requiredTotalCount)
    }

    @Test
    fun dangerousPermissionsListMatchesExpectedEngineCount() {
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.BLUETOOTH_CONNECT"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.POST_NOTIFICATIONS"))
        assertEquals(15, XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.size)
    }
}
