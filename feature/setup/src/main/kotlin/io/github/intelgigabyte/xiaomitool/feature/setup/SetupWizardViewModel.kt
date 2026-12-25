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
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import io.github.intelgigabyte.xiaomitool.core.adb.ShizukuStatus
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DiagnosticsParser
import io.github.intelgigabyte.xiaomitool.core.diagnostics.RomVariant
import io.github.intelgigabyte.xiaomitool.core.diagnostics.SystemPropReader
import io.github.intelgigabyte.xiaomitool.core.installer.ApkSessionInstaller
import io.github.intelgigabyte.xiaomitool.core.installer.InstallOutcome
import io.github.intelgigabyte.xiaomitool.core.installer.MicrogReleaseInstaller
import io.github.intelgigabyte.xiaomitool.core.installer.StagedApkInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

/**
 * Pure JVM-safe local readiness snapshot.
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
    val shizukuInstalledLocally: Boolean = false,
    val gmsInstalledLocally: Boolean = false,
    val gmsEnabledLocally: Boolean = false,
    val playStoreEnabledLocally: Boolean = false,
    val microgInstalledLocally: Boolean = false,
    val microgBundledOffline: Boolean = false,
    val androidAutoInstalled: Boolean = false,
) {
    val allCoreTogglesReady: Boolean
        get() = wifiConnected && devOptionsEnabled && usbDebuggingEnabled && wirelessDebuggingEnabled
}

data class ControlCenterUiState(
    val localReadiness: LocalReadiness = LocalReadiness(),
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NotInstalled,
    val adbState: AdbConnectionState = AdbConnectionState.Disconnected,
    val selectedCarBluetoothMac: String = "",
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
    val isPrivilegeConnected: Boolean get() = adbState is AdbConnectionState.Connected
    val isShizukuActive: Boolean
        get() = (adbState as? AdbConnectionState.Connected)?.backend == PrivilegeBackend.SHIZUKU_BINDER
    val hasVerifiedReport: Boolean get() = deepReport != null

    val isHyperOsFcmReady: Boolean
        get() = deepReport?.isHyperOsFcmUnblocked == true && deepReport.isNativeGmsActive

    val isMicrogReady: Boolean
        get() = deepReport?.isMicrogInstalled ?: localReadiness.microgInstalledLocally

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
    private val microgInstaller: MicrogReleaseInstaller,
    private val setupEngine: XiaomiSetupEngine,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ControlCenterUiState())
    val uiState: StateFlow<ControlCenterUiState> = _uiState.asStateFlow()
    private val silentConnectInFlight = AtomicBoolean(false)

    init {
        refreshLocalReadiness()

        viewModelScope.launch {
            adbSession.shizukuStatus.collect { st ->
                _uiState.update { it.copy(shizukuStatus = st) }
            }
        }

        viewModelScope.launch {
            deepDiagnostics.latestReport.collect { sharedReport ->
                _uiState.update { current ->
                    val autoSelectedMac = if (current.selectedCarBluetoothMac.isBlank()) {
                        sharedReport?.bondedBluetoothDevices?.firstOrNull()?.macAddress.orEmpty()
                    } else {
                        current.selectedCarBluetoothMac
                    }
                    current.copy(
                        deepReport = sharedReport,
                        selectedCarBluetoothMac = autoSelectedMac,
                    )
                }
            }
        }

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
        adbSession.refreshShizukuStatus()
        refreshLocalReadiness()
        trySilentReconnectIfEligible()
    }

    fun selectCarBluetoothMac(mac: String) {
        _uiState.update { it.copy(selectedCarBluetoothMac = mac) }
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

        val (shizukuInstalled, _) = probePackageState("moe.shizuku.privileged.api")
        val (gmsInstalled, gmsEnabled) = probePackageState("com.google.android.gms")
        val (_, playEnabled) = probePackageState("com.android.vending")
        val (xiaomiMicrogInstalled, xiaomiMicrogEnabled) = probePackageState(MicrogReleaseInstaller.XIAOMI_MICROG_PKG)
        val (userMicrogInstalled, userMicrogEnabled) = probePackageState(XiaomiSetupEngine.MICROG_USER_PKG)
        val (aaInstalled, aaEnabled) = probePackageState(XiaomiSetupEngine.ANDROID_AUTO_PKG)
        val bundledOffline = microgInstaller.isXiaomiMicrogBundledOffline()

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
                    shizukuInstalledLocally = shizukuInstalled,
                    gmsInstalledLocally = gmsInstalled,
                    gmsEnabledLocally = gmsEnabled,
                    playStoreEnabledLocally = playEnabled,
                    microgInstalledLocally = (xiaomiMicrogInstalled && xiaomiMicrogEnabled) || (userMicrogInstalled && userMicrogEnabled),
                    microgBundledOffline = bundledOffline,
                    androidAutoInstalled = aaInstalled && aaEnabled,
                ),
            )
        }
    }

    private fun trySilentReconnectIfEligible() {
        if (adbSession.isConnected || _uiState.value.isBusy) return
        val shizukuSt = adbSession.refreshShizukuStatus()
        val canBindShizuku = shizukuSt is ShizukuStatus.ReadyToBind || shizukuSt is ShizukuStatus.Bound
        val readiness = _uiState.value.localReadiness
        val canReconnectAdb = readiness.wifiConnected && readiness.wirelessDebuggingEnabled && adbSession.hasPairedHistory

        if (!canBindShizuku && !canReconnectAdb) return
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

    fun connectWithShizuku() {
        val current = adbSession.refreshShizukuStatus()
        when (current) {
            is ShizukuStatus.PermissionRequired -> {
                adbSession.requestShizukuPermission(
                    onGranted = { bindShizukuNow() },
                ).onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Could not request Shizuku permission.") }
                }
            }
            is ShizukuStatus.ReadyToBind, is ShizukuStatus.Bound -> {
                bindShizukuNow()
            }
            is ShizukuStatus.InstalledNotRunning -> {
                _uiState.update {
                    it.copy(errorMessage = "Shizuku is installed but not running yet. Tap 'Open Shizuku' to start it first.")
                }
            }
            is ShizukuStatus.NotInstalled -> {
                _uiState.update {
                    it.copy(errorMessage = "Shizuku is not installed. Tap 'Get Shizuku' or use Wireless ADB below.")
                }
            }
        }
    }

    private fun bindShizukuNow() {
        runTask("Binding Shizuku UserService (uid=2000)…") {
            adbSession.connectViaShizuku()
                .onSuccess { conn ->
                    _uiState.update {
                        it.copy(feedbackMessage = "Connected via Shizuku (uid=${conn.shellUid}). Inspecting HyperOS…")
                    }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Shizuku connection failed.") }
                }
        }
    }

    fun toggleShizukuFcmGuard(enabled: Boolean) {
        runTask(if (enabled) "Starting Shizuku Millet/FCM Watchdog…" else "Stopping Millet/FCM Watchdog…") {
            adbSession.setShizukuHyperOsFcmGuard(enabled)
                .onSuccess { st ->
                    _uiState.update {
                        it.copy(
                            shizukuStatus = st,
                            feedbackMessage = if (st.fcmGuardActive) {
                                "HyperOS Millet/Greezer Watchdog active in Shizuku daemon (repairs=${st.guardRepairCount})."
                            } else {
                                "Watchdog stopped."
                            },
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to update Shizuku Watchdog.") }
                }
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
                    _uiState.update { it.copy(feedbackMessage = "Paired & connected (uid=${conn.shellUid}). Inspecting HyperOS…") }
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
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid} @ ${conn.host}:${conn.port}). Inspecting HyperOS…") }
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
                    _uiState.update { it.copy(feedbackMessage = "Connected (uid=${conn.shellUid}). Inspecting HyperOS…") }
                    deepDiagnostics.runFullDiagnostics()
                    refreshLocalReadiness()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Connect failed.") }
                }
        }
    }

    fun disconnectPrivilege() {
        runTask("Disconnecting session…") {
            adbSession.disconnect()
            _uiState.update { it.copy(feedbackMessage = "Session disconnected.") }
        }
    }

    fun runUnblockFcmAndCorePlay() {
        runTask("Unfreezing HyperOS Millet, waking Core Play & starting background Watchdog…") {
            setupEngine.unblockHyperOsFcmAndCorePlay()
                .onSuccess { outcome ->
                    val ver = outcome.verificationReport
                    applyOutcomeFeedback(
                        outcome = outcome,
                        customSuccess = "Unblocked HyperOS Millet & Core Play (${outcome.actionReport.successCount} rules · FCM=${if (ver.fcmStatus.connected) "CONNECTED" else ver.fcmStatus.endpointSummary}).",
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "FCM & Core Play unblocking failed.") }
                }
        }
    }

    fun runInstallAndConfigureMicrog() {
        runTask("Installing bundled Xiaomi microG (app.revanced.android.gms)…") {
            microgInstaller.installXiaomiMicrog(
                preferBundledOffline = true,
                onStatus = { status -> _uiState.update { it.copy(busyMessage = status) } },
            )
                .onSuccess { res ->
                    if (res.requiresInstallViaUsbToggle) {
                        _uiState.update {
                            it.copy(errorMessage = "Xiaomi blocked package install: Turn ON 'Install via USB' in Developer Options and retry.")
                        }
                        return@onSuccess
                    }
                    val targetPkg = res.installedPackages.firstOrNull() ?: MicrogReleaseInstaller.XIAOMI_MICROG_PKG
                    _uiState.update { it.copy(busyMessage = "Granting Xiaomi microG permissions & Millet exemptions…") }
                    setupEngine.configureMicrogEnvironment(targetPkg)
                        .onSuccess { outcome ->
                            val srcLabel = if (res.installedFromBundledAsset) "offline bundled" else "GitHub"
                            applyOutcomeFeedback(
                                outcome = outcome,
                                customSuccess = "Installed & configured Xiaomi microG ${res.versionTag} ($srcLabel · $targetPkg).",
                            )
                        }
                        .onFailure { err ->
                            _uiState.update { it.copy(errorMessage = err.message ?: "microG installed, but permission grant failed.") }
                        }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Xiaomi microG install failed.") }
                }
        }
    }

    fun runDeepAndroidAutoInjection() {
        val carMac = _uiState.value.selectedCarBluetoothMac.takeIf { it.isNotBlank() }
        runTask("Enabling FirstActivityImpl USB AOA, Phenotype CDM Bypass, HyperOS BAL 10021 & Perms…") {
            setupEngine.injectDeepAndroidAutoProjection(
                carBluetoothMac = carMac,
                installMissingDependencyStubs = true,
                onProgressStatus = { status -> _uiState.update { it.copy(busyMessage = status) } },
            )
                .onSuccess { outcome ->
                    val ver = outcome.verificationReport
                    val usbNote = if (ver.aaUsbAccessoryHandlerActive) "USB AOA=ACTIVE" else "USB AOA=CHECK"
                    val roleNote = if (ver.isAutomotiveRoleHeld) "Role=GRANTED" else "Phenotype CDM Bypass=ON"
                    applyOutcomeFeedback(
                        outcome = outcome,
                        customSuccess = "Android Auto ready: $usbNote · ${ver.aaGrantedPermissionsCount}/${ver.aaExpectedPermissionsCount} perms · $roleNote.",
                    )
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Android Auto deep setup failed.") }
                }
        }
    }

    fun runUnlockSideloadedCarApps() {
        val apps = _uiState.value.deepReport?.sideloadedCarAppsToRebind.orEmpty()
        if (apps.isEmpty()) return
        runTask("Binding ${apps.size} car app(s) to com.android.vending…") {
            setupEngine.unlockCarAppsPlayStoreOrigin(apps)
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "Unlocked ${report.successCount}/${apps.size} car media/nav app(s) for Android Auto.",
                        )
                    }
                    deepDiagnostics.runFullDiagnostics()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Car app unlock failed.") }
                }
        }
    }

    fun runCleanDualAppsUser999() {
        runTask("Removing conflicting User 999 (Dual Apps) clones…") {
            setupEngine.cleanDualAppsConflictUser999()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "Cleaned Dual Apps (User 999) clones.",
                        )
                    }
                    deepDiagnostics.runFullDiagnostics()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Failed to clean User 999 clones.") }
                }
        }
    }

    fun runResetUsbCarHandshake() {
        runTask("Enabling FirstActivityImpl USB handler & preparing Android Auto foreground session…") {
            setupEngine.resetUsbAndCarHandshakeState()
                .onSuccess { report ->
                    deepDiagnostics.runFullDiagnostics()
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "USB AOA (FirstActivityImpl) enabled & Android Auto opened in foreground. Plug USB or start Head Unit Server (5277) now.",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.message ?: "Reset failed.") }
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
        adbSession.refreshShizukuStatus()
        refreshLocalReadiness()
    }

    fun runVerificationOnly() {
        runTask("Inspecting HyperOS, Millet/FCM, Xiaomi microG & Android Auto state…") {
            deepDiagnostics.runFullDiagnostics()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            deepReport = report,
                            feedbackMessage = "Verified: GMS=${report.gmsStatus.isEnabled} · FCM=${report.fcmStatus.connected} · AA perms=${report.aaGrantedPermissionsCount}/${report.aaExpectedPermissionsCount}.",
                        )
                    }
                    adbSession.refreshShizukuStatus()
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

    fun launchMicrogSettings() {
        runTask("Opening Xiaomi microG Settings…") {
            setupEngine.launchMicrogSettings()
                .onSuccess { msg -> _uiState.update { it.copy(feedbackMessage = msg) } }
                .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message ?: "Could not open microG Settings.") } }
        }
    }

    fun rollbackChanges() {
        runTask("Reverting system settings…") {
            setupEngine.rollbackChanges()
                .onSuccess { report ->
                    _uiState.update {
                        it.copy(
                            lastActionReport = report,
                            feedbackMessage = "Reverted ${report.successCount} settings.",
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
                            feedbackMessage = "Verified ${staged.size} APK file(s). Tap Install via Shizuku/ADB.",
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
        runTask("Installing via Shizuku/ADB (installer=com.android.vending)…") {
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

    fun buildAdbShizukuLogText(): String {
        val snapshot = _uiState.value
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return buildString {
            appendLine("=== XiaomiTool China — ADB / Shizuku Log ===")
            appendLine("Exported : ${fmt.format(Date())}")
            appendLine("Device   : ${snapshot.localReadiness.manufacturer} ${snapshot.localReadiness.model}".trim())
            appendLine("OS / ROM : ${snapshot.localReadiness.osVersionLabel} (${snapshot.localReadiness.romVariant}) · Android ${snapshot.localReadiness.androidRelease} (API ${snapshot.localReadiness.apiLevel})")
            appendLine("Session  : ${snapshot.adbState}")
            appendLine()

            snapshot.lastActionReport?.let { batch ->
                appendLine("--- Last Command Batch (${batch.successCount}/${batch.requiredTotalCount} applied) ---")
                batch.results.forEach { item ->
                    appendLine("[${item.status}] ${item.label}")
                    appendLine("  cmd   : ${item.command}")
                    if (item.detail.isNotBlank()) {
                        appendLine("  detail: ${item.detail}")
                    }
                }
                appendLine()
            }

            appendLine("--- Live Shizuku / ADB Command History (${snapshot.commandLogs.size} entries) ---")
            if (snapshot.commandLogs.isEmpty()) {
                appendLine("(No commands recorded)")
            } else {
                snapshot.commandLogs.forEach { entry ->
                    val ts = fmt.format(Date(entry.timestampMs))
                    appendLine("[$ts] [exit=${entry.exitCode}] $ ${entry.command}")
                    if (entry.outputPreview.isNotBlank()) {
                        entry.outputPreview.lines().forEach { line ->
                            appendLine("    $line")
                        }
                    }
                }
            }

            snapshot.deepReport?.let { rep ->
                appendLine()
                appendLine("--- Deep Diagnostics Snapshot ---")
                appendLine(rep.toShareableReport())
            }
        }
    }

    fun exportLogsToTxtUri(uri: Uri) {
        viewModelScope.launch {
            val content = buildAdbShizukuLogText()
            val writeResult = withContext(Dispatchers.IO) {
                runCatching {
                    val out = context.contentResolver.openOutputStream(uri, "wt")
                        ?: context.contentResolver.openOutputStream(uri)
                        ?: error("Cannot open output stream for selected file.")
                    out.bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write(content)
                    }
                }
            }
            writeResult
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            feedbackMessage = "Saved ADB/Shizuku log (.txt) (${it.commandLogs.size} command entries).",
                            errorMessage = null,
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.message ?: "Failed to export .txt log.")
                    }
                }
        }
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
