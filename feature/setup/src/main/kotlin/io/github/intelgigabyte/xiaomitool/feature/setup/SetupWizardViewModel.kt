package io.github.intelgigabyte.xiaomitool.feature.setup

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject

enum class SetupStep(
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
) {
    WELCOME_DEVICE_CHECK(
        titleRes = R.string.setup_step_welcome_title,
        descriptionRes = R.string.setup_step_welcome_desc,
    ),
    GUIDED_MANUAL_STEPS(
        titleRes = R.string.setup_step_manual_title,
        descriptionRes = R.string.setup_step_manual_desc,
    ),
    WIRELESS_ADB_PAIRING(
        titleRes = R.string.setup_step_pairing_title,
        descriptionRes = R.string.setup_step_pairing_desc,
    ),
    DIAGNOSTICS(
        titleRes = R.string.setup_step_diagnostics_title,
        descriptionRes = R.string.setup_step_diagnostics_desc,
    ),
    DOWNLOAD_AND_VERIFY(
        titleRes = R.string.setup_step_download_title,
        descriptionRes = R.string.setup_step_download_desc,
    ),
    INSTALL_PACKAGES(
        titleRes = R.string.setup_step_install_title,
        descriptionRes = R.string.setup_step_install_desc,
    ),
    GRANT_PERMISSIONS(
        titleRes = R.string.setup_step_permissions_title,
        descriptionRes = R.string.setup_step_permissions_desc,
    ),
    FINAL_VERIFICATION(
        titleRes = R.string.setup_step_verify_title,
        descriptionRes = R.string.setup_step_verify_desc,
    ),
}

data class SetupWizardUiState(
    val currentStep: SetupStep = SetupStep.WELCOME_DEVICE_CHECK,
) {
    val stepIndex: Int get() = currentStep.ordinal
    val totalSteps: Int get() = SetupStep.entries.size
    val canGoBack: Boolean get() = stepIndex > 0
    val isLastStep: Boolean get() = stepIndex == totalSteps - 1
    val progress: Float get() = (stepIndex + 1).toFloat() / totalSteps.toFloat()
    val progressPercent: Int get() = (progress * 100).toInt()
}

@HiltViewModel
class SetupWizardViewModel @Inject constructor() : ViewModel() {
    private val _uiState = MutableStateFlow(SetupWizardUiState())
    val uiState: StateFlow<SetupWizardUiState> = _uiState.asStateFlow()

    fun nextStep() {
        _uiState.update { state ->
            val nextIdx = (state.stepIndex + 1).coerceAtMost(SetupStep.entries.lastIndex)
            state.copy(currentStep = SetupStep.entries[nextIdx])
        }
    }

    fun previousStep() {
        _uiState.update { state ->
            val prevIdx = (state.stepIndex - 1).coerceAtLeast(0)
            state.copy(currentStep = SetupStep.entries[prevIdx])
        }
    }

    fun selectStep(step: SetupStep) {
        _uiState.update { it.copy(currentStep = step) }
    }

    fun restart() {
        _uiState.value = SetupWizardUiState()
    }
}
