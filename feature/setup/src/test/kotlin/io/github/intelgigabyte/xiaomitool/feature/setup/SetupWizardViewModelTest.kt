package io.github.intelgigabyte.xiaomitool.feature.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupWizardViewModelTest {
    @Test
    fun advancesAndRewindsWizardState() {
        val vm = SetupWizardViewModel()
        assertEquals(SetupStep.WELCOME_DEVICE_CHECK, vm.uiState.value.currentStep)
        assertFalse(vm.uiState.value.canGoBack)

        vm.nextStep()
        assertEquals(SetupStep.GUIDED_MANUAL_STEPS, vm.uiState.value.currentStep)
        assertTrue(vm.uiState.value.canGoBack)

        vm.previousStep()
        assertEquals(SetupStep.WELCOME_DEVICE_CHECK, vm.uiState.value.currentStep)

        vm.selectStep(SetupStep.DIAGNOSTICS)
        assertEquals(SetupStep.DIAGNOSTICS, vm.uiState.value.currentStep)

        repeat(SetupStep.entries.size + 2) { vm.nextStep() }
        assertTrue(vm.uiState.value.isLastStep)

        vm.restart()
        assertEquals(SetupStep.WELCOME_DEVICE_CHECK, vm.uiState.value.currentStep)
    }
}
