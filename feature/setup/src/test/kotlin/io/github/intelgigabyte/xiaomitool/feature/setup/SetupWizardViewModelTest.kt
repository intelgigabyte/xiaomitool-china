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
        assertFalse(state.localReadiness.allCoreTogglesReady)

        val ready = state.copy(
            adbState = AdbConnectionState.Connected("127.0.0.1", 5555, 2000, "uid=2000(shell)"),
            localReadiness = LocalReadiness(
                wifiConnected = true,
                devOptionsEnabled = true,
                usbDebuggingEnabled = true,
                wirelessDebuggingEnabled = true,
            ),
        )
        assertTrue(ready.isAdbConnected)
        assertTrue(ready.localReadiness.allCoreTogglesReady)
    }

    @Test
    fun dangerousPermissionsListMatchesExpectedEngineCount() {
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.BLUETOOTH_CONNECT"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.POST_NOTIFICATIONS"))
        assertEquals(15, XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.size)
    }
}
