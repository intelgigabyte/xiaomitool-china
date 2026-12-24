package io.github.intelgigabyte.xiaomitool.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupWizardViewModelTest {
    @Test
    fun wizardUiStateComputesStepBoundsAndProgress() {
        val initial = SetupWizardUiState()
        assertEquals(SetupStep.WELCOME_DEVICE_CHECK, initial.currentStep)
        assertFalse(initial.canGoBack)
        assertFalse(initial.isLastStep)
        assertEquals(8, initial.totalSteps)
        assertEquals(12, initial.progressPercent)

        val mid = initial.copy(currentStep = SetupStep.DIAGNOSTICS)
        assertTrue(mid.canGoBack)
        assertEquals(50, mid.progressPercent)

        val last = initial.copy(currentStep = SetupStep.FINAL_VERIFICATION)
        assertTrue(last.isLastStep)
        assertEquals(100, last.progressPercent)
    }

    @Test
    fun dangerousPermissionsListCoversCoreAndroidAutoPermissions() {
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.BLUETOOTH_CONNECT"))
        assertTrue(XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.contains("android.permission.POST_NOTIFICATIONS"))
        assertEquals(15, XiaomiSetupEngine.DANGEROUS_AA_PERMISSIONS.size)
    }
}
