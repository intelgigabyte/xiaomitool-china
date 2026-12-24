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
import java.util.concurrent.atomic.AtomicBoolean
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
    val localWifiIp: String = "127.0.0.1",
    val wifiConnected: Boolean = false,
    val devOptionsEnabled: Boolean = false,
    val usbDebuggingEnabled: Boolean = false,
    val wirelessDebuggingEnabled: Boolean = false,
    val gmsInstalledLocally: Boolean = false,
    val gmsEnabledLocally: Boolean = false,
    val playStoreEnabledLocally: Boolean = false,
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

    val isNativeGmsActive: Boolean
        get() = deepReport?.isNativeGmsActive
            ?: (localReadiness.gmsEnabledLocally && localReadiness.playStoreEnabledLocally)

    val isAndroidAutoInstalled: Boolean
        get() = deepReport?.isAndroidAutoInstalled ?: localReadiness.androidAutoInstalled

    val isAndroidAutoFullyPermitted: Boolean
        get() = deepReport?.isAndroidAutoFullyPermitted == true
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
    private val silentConnectInFlight = AtomicBoolean(false)

    init {
        refreshLocalReadiness()

        // Keep deepReport synchronized across Control and Diagnostics tabs
        viewModelScope.launch {
            deepDiagnostics.latestReport.collect { sharedReport ->
                _uiState.update { it.copy(deepReport = sharedReport) }
            }
        }

        // React to ADB connection state changes (including pairing completed from notification shade!)
        viewModelScope.launch {
            adbSession.connectionState.collect { state ->
                _uiState.update { it.copy(adbState = state) }
                if (state is AdbConnectionState.Connected && deepDiagnostics.latestReport.value == null && !_uiState.value.isBusy) {
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
            }
        }

        viewModelScope.launch {
            adbSession.commandLogs.collect { logs ->
                _uiState.update { it.copy(commandLogs = logs) }
            }
        }
    }

    fun onScreenResumed() {
        refreshLocalReadiness()
        trySilentReconnectIfEligible()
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

        val localIp = adbSession.detectLocalHostIp()

        val devEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)

        val usbDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)

        val wifiDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)

        val (gmsInstalled, gmsEnabled) = probePackageState("com.google.android.gms")
        val (_, playEnabled) = probePackageState("com.android.vending")
        val (aaInstalled, aaEnabled) = probePackageState(XiaomiSetupEngine.ANDROID_AUTO_PKG)
        val (carWithInstalled, _) = probePackageState(XiaomiSetupEngine.CARWITH_PKG)

        _uiState.update {
            it.copy(
                localReadiness = LocalReadiness(
                    manufacturer = Build.MANUFACTURER.replaceFirstChar { c -> c.uppercase() },
                    model = Build.MODEL,
                    osVersionLabel = osVersion.ifBlank { "Android ${Build.VERSION.RELEASE}" },
                    romVariant = rom,
                    androidRelease = Build.VERSION.RELEASE,
                    apiLevel = Build.VERSION.SDK_INT,
                    localWifiIp = localIp,
                    wifiConnected = wifi,
                    devOptionsEnabled = devEnabled,
                    usbDebuggingEnabled = usbDebug,
                    wirelessDebuggingEnabled = wifiDebug,
                    gmsInstalledLocally = gmsInstalled,
                    gmsEnabledLocally = gmsEnabled,
                    playStoreEnabledLocally = playEnabled,
                    androidAutoInstalled = aaInstalled && aaEnabled,
                    carWithInstalled = carWithInstalled,
                ),
            )
        }
    }

    private fun trySilentReconnectIfEligible() {
        val readiness = _uiState.value.localReadiness
        if (!readiness.wifiConnected || !readiness.wirelessDebuggingEnabled) return
        if (adbSession.isConnected || !adbSession.hasPairedHistory || _uiState.value.isBusy) return
        if (!silentConnectInFlight.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                val res = adbSession.trySilentAutoConnect()
                if (res.isSuccess) {
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
            } finally {
                silentConnectInFlight.set(false)
            }
        }
    }

    /**
     * Returns `(installedForUser0, enabledForUser0)`.
     */
    private fun probePackageState(pkg: String): Pair<Boolean, Boolean> {
        return runCatching {
            val pm = context.packageManager
            val flags = PackageManager.MATCH_DISABLED_COMPONENTS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, flags)
            }
            true to (info.applicationInfo?.enabled ?: false)
        }.getOrElse {
            // Check if present as dormant uninstalled system stub
            val stubPresent = runCatching {
                val pm = context.packageManager
                val stubFlags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(stubFlags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, stubFlags)
                }
                true
            }.getOrDefault(false)
            stubPresent to false
        }
    }

    fun pairManually(host: String, portStr: String, code: String) {
        val port = portStr.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            _uiState.update { it.copy(errorMessage = "Invalid pairing port.") }
            return
        }
        val effectiveHost = host.trim().ifBlank { _uiState.value.localReadiness.localWifiIp }
        runTask("Pairing $effectiveHost:$port…") {
            adbSession.pairAndConnect(effectiveHost, port, code)
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Paired & connected (uid=${conn.shellUid}). Inspecting ROM…") }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Pairing failed.") }
                }
        }
    }

    fun autoConnectAdb() {
        runTask("Scanning Wireless ADB…") {
            adbSession.autoConnect()
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid} @ ${conn.host}:${conn.port}). Inspecting ROM…") }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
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
        val effectiveHost = host.trim().ifBlank { _uiState.value.localReadiness.localWifiIp }
        runTask("Connecting to $effectiveHost:$port…") {
            adbSession.connectManual(effectiveHost, port)
                .onSuccess { conn ->
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid}). Inspecting ROM…") }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Connect failed.") }
                }
        }
    }

    fun disconnectAdb() {
        runTask("Disconnecting ADB…") {
            adbSession.disconnect()
            _uiState.update { it.copy(feedbackMessage = "ADB disconnected.") }
        }
    }

    fun runStep2EnableGms() {
        runTask("Enabling native GMS, GSF & Google Play Store via ADB…") {
            setupEngine.enableNativeGmsAndVerify()
                .onSuccess { outcome ->
                    applyOutcomeFeedback(
                        outcome = outcome,
                        customSuccess = "Google Basic Services & Play Store enabled (${outcome.actionReport.successCount} commands applied).",
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to enable GMS.") }
                }
        }
    }

    fun runStep3ConfigureAndroidAuto() {
        runTask("Granting Android Auto permissions & HyperOS background rules…") {
            setupEngine.configureAndroidAutoAndVerify()
                .onSuccess { outcome ->
                    val ver = outcome.verificationReport
                    applyOutcomeFeedback(
                        outcome = outcome,
                        customSuccess = "Configured Android Auto: ${ver.aaGrantedPermissionsCount}/${ver.aaExpectedPermissionsCount} runtime permissions verified by OS.",
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Android Auto configuration failed.") }
                }
        }
    }

    private fun applyOutcomeFeedback(outcome: AutoSetupOutcome, customSuccess: String) {
        val action = outcome.actionReport
        _uiState.update {
            it.copy(
                lastActionReport = action,
                deepReport = outcome.verificationReport,
                feedbackMessage = customSuccess,
                errorMessage = if (action.requiresSecuritySettings) {
                    "Xiaomi blocked pm grant/appops: Turn ON 'USB debugging (Security settings)' in Developer Options (requires Mi Account + SIM), then run again."
                } else {
                    null
                },
            )
        }
        refreshLocalReadiness()
    }

    fun runVerificationOnly() {
        runTask("Querying real OS state via ADB…") {
            deepDiagnostics.runFullDiagnostics()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            deepReport = report,
                            feedbackMessage = "OS state verified (GMS=${report.gmsStatus.isEnabled}, AA perms=${report.aaGrantedPermissionsCount}/${report.aaExpectedPermissionsCount}).",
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
        runTask("Opening Android Auto…") {
            setupEngine.launchAndroidAuto()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Could not open Android Auto.") } }
        }
    }

    fun launchCarWith() {
        runTask("Opening Xiaomi CarWith…") {
            setupEngine.launchXiaomiCarWith()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Could not open CarWith.") } }
        }
    }

    fun rollbackChanges() {
        runTask("Reverting ADB changes…") {
            setupEngine.rollbackChanges()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "Reverted ${report.successCount} ADB settings.",
                        )
                    }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Rollback failed.") }
                }
        }
    }

    fun stageLocalApks(uris: List<Uri>) {
        if (uris.isEmpty()) return
        runTask("Inspecting selected APK / bundle…") {
            installer.stageFromUris(uris)
                .onSuccess { staged ->
                    _uiState.update {
                        it.copy(
                            stagedApks = staged,
                            installOutcome = null,
                            feedbackMessage = "Verified ${staged.size} APK file(s). Tap Install via ADB.",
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
        runTask("Installing via ADB (installer=com.android.vending)…") {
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
                                "Blocked by Xiaomi: Turn ON 'Install via USB' in Developer Options and retry."
                            } else {
                                null
                            },
                        )
                    }
                    deepDiagnostics.runFullDiagnostics()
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
