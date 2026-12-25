package io.github.intelgigabyte.xiaomitool.feature.setup

import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import io.github.intelgigabyte.xiaomitool.core.installer.MicrogInstallFlavor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupWizardViewModelTest {
    @Test
    fun controlCenterStateSupportsBothShizukuAndWirelessAdbBackends() {
        val state = ControlCenterUiState()
        assertFalse(state.isPrivilegeConnected)
        assertFalse(state.isShizukuActive)
        assertFalse(state.hasVerifiedReport)

        val shizukuReady = state.copy(
            adbState = AdbConnectionState.Connected(
                host = "shizuku",
                port = 0,
                shellUid = 2000,
                idSummary = "uid=2000(shell)",
                backend = PrivilegeBackend.SHIZUKU_BINDER,
            ),
            localReadiness = LocalReadiness(
                localWifiIp = "192.168.1.25",
                wifiConnected = true,
                devOptionsEnabled = true,
                usbDebuggingEnabled = true,
                wirelessDebuggingEnabled = true,
                gmsInstalledLocally = true,
                androidAutoInstalled = true,
            ),
        )
        assertTrue(shizukuReady.isPrivilegeConnected)
        assertTrue(shizukuReady.isShizukuActive)
        assertTrue(shizukuReady.isAndroidAutoInstalled)
        assertEquals(MicrogInstallFlavor.USER_SIDE_BY_SIDE, shizukuReady.recommendedMicrogFlavor)

        val noFactoryGms = state.copy(
            localReadiness = LocalReadiness(gmsInstalledLocally = false),
        )
        assertEquals(MicrogInstallFlavor.FULL_REPLACEMENT_HW, noFactoryGms.recommendedMicrogFlavor)
    }

    @Test
    fun batchActionReportSeparatesRequiredFromSystemRestrictedProbes() {
        val report = BatchActionReport(
            results = listOf(
                CommandItemResult("Unfreeze Millet", "settings put system MILLET_NO_RESTRICT_APP ...", CommandItemStatus.SUCCESS, "OK"),
                CommandItemResult("Role Bypass", "cmd role add-role-holder ...", CommandItemStatus.SYSTEM_RESTRICTED, "systemOnly"),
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
