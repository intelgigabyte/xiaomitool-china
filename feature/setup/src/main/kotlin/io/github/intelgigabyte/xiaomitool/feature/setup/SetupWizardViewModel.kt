package io.github.intelgigabyte.xiaomitool.feature.setup

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.intelgigabyte.xiaomitool.core.adb.AdbCommandLog
import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DiagnosticsParser
import io.github.intelgigabyte.xiaomitool.core.diagnostics.RomVariant
import io.github.intelgigabyte.xiaomitool.core.diagnostics.SystemPropReader
import io.github.intelgigabyte.xiaomitool.core.installer.ApkSessionInstaller
import io.github.intelgigabyte.xiaomitool.core.installer.InstallOutcome
import io.github.intelgigabyte.xiaomitool.core.installer.StagedApkInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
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
    ENABLE_GMS(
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

data class LocalReadiness(
    val manufacturer: String = "",
    val model: String = "",
    val osVersionLabel: String = "",
    val romVariant: RomVariant = RomVariant.UNKNOWN,
    val androidRelease: String = "",
    val apiLevel: Int = 0,
    val wifiConnected: Boolean = false,
    val devOptionsEnabled: Boolean = false,
    val usbDebuggingEnabled: Boolean = false,
    val wirelessDebuggingEnabled: Boolean = false,
)

data class SetupWizardUiState(
    val currentStep: SetupStep = SetupStep.WELCOME_DEVICE_CHECK,
    val localReadiness: LocalReadiness = LocalReadiness(),
    val adbState: AdbConnectionState = AdbConnectionState.Disconnected,
    val commandLogs: List<AdbCommandLog> = emptyList(),
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val deepReport: DeepDiagnosticsReport? = null,
    val gmsEnableReport: BatchActionReport? = null,
    val stagedApks: List<StagedApkInfo> = emptyList(),
    val installOutcome: InstallOutcome? = null,
    val permissionsReport: BatchActionReport? = null,
    val rollbackReport: BatchActionReport? = null,
) {
    val stepIndex: Int get() = currentStep.ordinal
    val totalSteps: Int get() = SetupStep.entries.size
    val canGoBack: Boolean get() = stepIndex > 0
    val isLastStep: Boolean get() = stepIndex == totalSteps - 1
    val progress: Float get() = (stepIndex + 1).toFloat() / totalSteps.toFloat()
    val progressPercent: Int get() = (progress * 100).toInt()
}

@HiltViewModel
class SetupWizardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
    private val installer: ApkSessionInstaller,
    private val setupEngine: XiaomiSetupEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SetupWizardUiState())
    val uiState: StateFlow<SetupWizardUiState> = _uiState.asStateFlow()

    init {
        refreshLocalReadiness()
        viewModelScope.launch {
            adbSession.connectionState.collect { state ->
                _uiState.update { it.copy(adbState = state) }
            }
        }
        viewModelScope.launch {
            adbSession.commandLogs.collect { logs ->
                _uiState.update { it.copy(commandLogs = logs) }
            }
        }
    }

    fun refreshLocalReadiness() {
        val osVersion = SystemPropReader.readXiaomiOsVersion()
        val region = SystemPropReader.get("ro.miui.region")
        val modDev = SystemPropReader.get("ro.product.mod_device")
        val inc = SystemPropReader.get("ro.build.version.incremental", Build.VERSION.INCREMENTAL)
        val rom = DiagnosticsParser.detectRomVariant(region, modDev, inc)

        val wifi = runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)

        val devEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val usbDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)

        val wifiDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)

        _uiState.update {
            it.copy(
                localReadiness = LocalReadiness(
                    manufacturer = Build.MANUFACTURER.replaceFirstChar { c -> c.uppercase() },
                    model = Build.MODEL,
                    osVersionLabel = osVersion.ifBlank { "Android ${Build.VERSION.RELEASE}" },
                    romVariant = rom,
                    androidRelease = Build.VERSION.RELEASE,
                    apiLevel = Build.VERSION.SDK_INT,
                    wifiConnected = wifi,
                    devOptionsEnabled = devEnabled,
                    usbDebuggingEnabled = usbDebug,
                    wirelessDebuggingEnabled = wifiDebug,
                ),
            )
        }
    }

    fun nextStep() {
        _uiState.update { state ->
            val nextIdx = (state.stepIndex + 1).coerceAtMost(SetupStep.entries.lastIndex)
            state.copy(currentStep = SetupStep.entries[nextIdx], errorMessage = null, feedbackMessage = null)
        }
    }

    fun previousStep() {
        _uiState.update { state ->
            val prevIdx = (state.stepIndex - 1).coerceAtLeast(0)
            state.copy(currentStep = SetupStep.entries[prevIdx], errorMessage = null, feedbackMessage = null)
        }
    }

    fun selectStep(step: SetupStep) {
        _uiState.update { it.copy(currentStep = step, errorMessage = null, feedbackMessage = null) }
    }

    fun restart() {
        _uiState.update { it.copy(currentStep = SetupStep.WELCOME_DEVICE_CHECK, errorMessage = null, feedbackMessage = null) }
        refreshLocalReadiness()
    }

    fun pairManually(host: String, portStr: String, code: String) {
        val port = portStr.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            _uiState.update { it.copy(errorMessage = "Invalid pairing port.") }
            return
        }
        runTask("Pairing $host:$port…") {
            adbSession.pairAndConnect(host.trim().ifBlank { "127.0.0.1" }, port, code)
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Paired & connected (uid=${conn.shellUid})") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Pairing failed") }
                }
        }
    }

    fun autoConnectAdb() {
        runTask("Auto-discovering Wireless ADB…") {
            adbSession.autoConnect()
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid})") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Auto-connect failed") }
                }
        }
    }

    fun connectManually(host: String, portStr: String) {
        val port = portStr.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            _uiState.update { it.copy(errorMessage = "Invalid connect port.") }
            return
        }
        runTask("Connecting to $host:$port…") {
            adbSession.connectManual(host.trim().ifBlank { "127.0.0.1" }, port)
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid})") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Connect failed") }
                }
        }
    }

    fun disconnectAdb() {
        runTask("Disconnecting ADB…") {
            adbSession.disconnect()
            _uiState.update { it.copy(feedbackMessage = "Disconnected.") }
        }
    }

    fun runDeepDiagnostics() {
        runTask("Running deep ADB diagnostics…") {
            deepDiagnostics.runFullDiagnostics()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            deepReport = report,
                            feedbackMessage = "Diagnostics complete: ${report.romVariant} · ${report.recommendedStrategy}",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Diagnostics failed") }
                }
        }
    }

    fun enableNativeGms() {
        runTask("Enabling native GMS / GSF / Play Store…") {
            setupEngine.enableNativeGms()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            gmsEnableReport = report,
                            feedbackMessage = "Completed ${report.successCount}/${report.totalCount} GMS actions.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "GMS enable failed") }
                }
        }
    }

    fun stageLocalApks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask("Inspecting & verifying selected APK(s)…") {
            installer.stageFromUris(uris)
                .onSuccess { staged ->
                    _uiState.update {
                        it.copy(
                            stagedApks = staged,
                            installOutcome = null,
                            feedbackMessage = "Verified ${staged.size} APK file(s). Ready to install via ADB.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to inspect APK(s)") }
                }
        }
    }

    fun downloadAndStageApk(url: String, expectedSha256: String) {
        runTask("Downloading APK…") {
            installer.downloadAndStage(
                url = url,
                expectedSha256 = expectedSha256.ifBlank { null },
                onProgress = { read, total ->
                    val pct = if (total > 0) "${(read * 100 / total)}%" else "${read / 1024} KB"
                    _uiState.update { it.copy(busyMessage = "Downloading… $pct") }
                },
            )
                .onSuccess { staged ->
                    _uiState.update {
                        it.copy(
                            stagedApks = staged,
                            installOutcome = null,
                            feedbackMessage = "Downloaded & verified ${staged.size} APK file(s).",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Download failed") }
                }
        }
    }

    fun installStagedApks() {
        val apks = _uiState.value.stagedApks
        if (apks.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Select or download APK file(s) first.") }
            return
        }
        runTask("Installing via ADB (Play Store source)…") {
            installer.installViaAdb(
                apks = apks,
                onStatus = { status -> _uiState.update { it.copy(busyMessage = status) } },
            )
                .onSuccess { outcome ->
                    _uiState.update {
                        it.copy(
                            installOutcome = outcome,
                            feedbackMessage = if (outcome.requiresInstallViaUsbToggle) null else "Install succeeded: ${outcome.installedPackageNames.joinToString()}",
                            errorMessage = if (outcome.requiresInstallViaUsbToggle) {
                                "Blocked by Xiaomi: Enable 'Install via USB' in Developer Options and retry."
                            } else {
                                null
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "APK install failed") }
                }
        }
    }

    fun applyPermissionsMatrix() {
        runTask("Applying Android Auto permissions matrix…") {
            setupEngine.applyAndroidAutoPermissions()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            permissionsReport = report,
                            feedbackMessage = "Granted ${report.successCount}/${report.totalCount} items.",
                            errorMessage = if (report.requiresSecuritySettings) {
                                "Xiaomi blocked pm grant/appops: Enable 'USB debugging (Security settings)' in Developer Options (requires Mi Account + SIM)."
                            } else {
                                null
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Permission grant failed") }
                }
        }
    }

    fun launchAndroidAuto() {
        runTask("Launching Android Auto…") {
            setupEngine.launchAndroidAuto()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Launch failed") } }
        }
    }

    fun rollbackChanges() {
        runTask("Reverting changes…") {
            setupEngine.rollbackChanges()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            rollbackReport = report,
                            feedbackMessage = "Reverted ${report.successCount}/${report.totalCount} changes.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Rollback failed") }
                }
        }
    }

    fun clearLogs() {
        adbSession.clearLogs()
    }

    private fun runTask(label: String, block: suspend () -> Unit) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, busyMessage = label, errorMessage = null, feedbackMessage = null) }
            try {
                block()
            } finally {
                _uiState.update { it.copy(isBusy = false, busyMessage = null) }
            }
        }
    }
}
