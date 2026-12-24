package io.github.intelgigabyte.xiaomitool.feature.setup

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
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

/**
 * Pure JVM-safe local readiness snapshot (no non-null Android Build.* defaults).
 */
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
    val androidAutoInstalled: Boolean = false,
    val carWithInstalled: Boolean = false,
) {
    val allCoreTogglesReady: Boolean
        get() = wifiConnected && devOptionsEnabled && usbDebuggingEnabled && wirelessDebuggingEnabled
}

data class ControlCenterUiState(
    val localReadiness: LocalReadiness = LocalReadiness(),
    val adbState: AdbConnectionState = AdbConnectionState.Disconnected,
    val commandLogs: List<AdbCommandLog> = emptyList(),
    val isBusy: Boolean = false,
    val busyMessage: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
    val deepReport: DeepDiagnosticsReport? = null,
    val lastActionReport: BatchActionReport? = null,
    val stagedApks: List<StagedApkInfo> = emptyList(),
    val installOutcome: InstallOutcome? = null,
) {
    val isAdbConnected: Boolean get() = adbState is AdbConnectionState.Connected
    val hasVerifiedReport: Boolean get() = deepReport != null
    val isAndroidAutoReadyForAction: Boolean
        get() = (deepReport?.androidAutoStatus?.versionName != null) || localReadiness.androidAutoInstalled
}

@HiltViewModel
class SetupWizardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
    private val installer: ApkSessionInstaller,
    private val setupEngine: XiaomiSetupEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ControlCenterUiState())
    val uiState: StateFlow<ControlCenterUiState> = _uiState.asStateFlow()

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

        val aaInstalled = isPackageInstalled(XiaomiSetupEngine.ANDROID_AUTO_PKG)
        val carWithInstalled = isPackageInstalled(XiaomiSetupEngine.CARWITH_PKG)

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
                    androidAutoInstalled = aaInstalled,
                    carWithInstalled = carWithInstalled,
                ),
            )
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            val pm = context.packageManager
            val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, flags)
            }
            true
        }.getOrDefault(false)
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
                    _uiState.update { it.copy(feedbackMessage = "Paired & connected (uid=${conn.shellUid}). Running verification…") }
                    deepDiagnostics.runFullDiagnostics().onSuccess { report ->
                        _uiState.update { it.copy(deepReport = report) }
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Pairing failed.") }
                }
        }
    }

    fun autoConnectAdb() {
        runTask("Connecting Wireless ADB…") {
            adbSession.autoConnect()
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid}). Verifying system…") }
                    deepDiagnostics.runFullDiagnostics().onSuccess { report ->
                        _uiState.update { it.copy(deepReport = report) }
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Auto-connect failed.") }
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
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid}). Verifying system…") }
                    deepDiagnostics.runFullDiagnostics().onSuccess { report ->
                        _uiState.update { it.copy(deepReport = report) }
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Connect failed.") }
                }
        }
    }

    fun disconnectAdb() {
        runTask("Disconnecting ADB…") {
            adbSession.disconnect()
            _uiState.update { it.copy(feedbackMessage = "Disconnected.") }
        }
    }

    fun runOneTapAutoConfigure() {
        runTask("Configuring GMS, permissions & HyperOS rules, then re-verifying…") {
            setupEngine.runFullAutoSetup()
                .onSuccess { outcome ->
                    val action = outcome.actionReport
                    val ver = outcome.verificationReport
                    val summary = if (outcome.androidAutoInstalled) {
                        "Applied ${action.successCount}/${action.totalCount} commands · OS verified ${ver.aaGrantedPermissionsCount}/${ver.aaExpectedPermissionsCount} AA runtime perms."
                    } else {
                        "Enabled native GMS (${action.successCount}/${action.totalCount}). Android Auto is not installed yet — install from Play Store then run again."
                    }
                    _uiState.update {
                        it.copy(
                            lastActionReport = action,
                            deepReport = ver,
                            feedbackMessage = summary,
                            errorMessage = if (action.requiresSecuritySettings) {
                                "Xiaomi blocked pm grant/appops: Enable 'USB debugging (Security settings)' in Developer Options (requires Mi Account + SIM)."
                            } else {
                                null
                            },
                        )
                    }
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Auto-configure failed.") }
                }
        }
    }

    fun runVerificationOnly() {
        runTask("Querying OS state via ADB…") {
            deepDiagnostics.runFullDiagnostics()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            deepReport = report,
                            feedbackMessage = "Verified: ${report.aaGrantedPermissionsCount}/${report.aaExpectedPermissionsCount} AA perms · ${report.feasibilityVerdict}",
                        )
                    }
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Verification failed.") }
                }
        }
    }

    fun launchAndroidAuto() {
        runTask("Launching Android Auto…") {
            setupEngine.launchAndroidAuto()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Could not launch Android Auto.") } }
        }
    }

    fun launchCarWith() {
        runTask("Launching Xiaomi CarWith…") {
            setupEngine.launchXiaomiCarWith()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Could not launch CarWith.") } }
        }
    }

    fun rollbackChanges() {
        runTask("Reverting ADB changes…") {
            setupEngine.rollbackChanges()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "Reverted ${report.successCount}/${report.totalCount} changes.",
                        )
                    }
                    deepDiagnostics.runFullDiagnostics().onSuccess { ver ->
                        _uiState.update { it.copy(deepReport = ver) }
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Rollback failed.") }
                }
        }
    }

    fun stageLocalApks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask("Verifying selected APK file(s)…") {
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
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to inspect APK(s).") }
                }
        }
    }

    fun installStagedApks() {
        val apks = _uiState.value.stagedApks
        if (apks.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Select APK file(s) first.") }
            return
        }
        runTask("Installing via ADB (source=com.android.vending)…") {
            installer.installViaAdb(
                apks = apks,
                onStatus = { status -> _uiState.update { it.copy(busyMessage = status) } },
            )
                .onSuccess { outcome ->
                    _uiState.update {
                        it.copy(
                            installOutcome = outcome,
                            feedbackMessage = if (outcome.requiresInstallViaUsbToggle) null else "Installed: ${outcome.installedPackageNames.joinToString()}",
                            errorMessage = if (outcome.requiresInstallViaUsbToggle) {
                                "Blocked by Xiaomi: Enable 'Install via USB' in Developer Options and retry."
                            } else {
                                null
                            },
                        )
                    }
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "APK install failed.") }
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
