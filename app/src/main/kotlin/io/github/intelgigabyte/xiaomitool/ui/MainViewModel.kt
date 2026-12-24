package io.github.intelgigabyte.xiaomitool.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.intelgigabyte.xiaomitool.BuildConfig
import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.auth.AuthGate
import io.github.intelgigabyte.xiaomitool.core.auth.AuthState
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
import io.github.intelgigabyte.xiaomitool.data.AppLanguage
import io.github.intelgigabyte.xiaomitool.data.LocalDeviceInspector
import io.github.intelgigabyte.xiaomitool.data.LocalDeviceSnapshot
import io.github.intelgigabyte.xiaomitool.data.ThemeMode
import io.github.intelgigabyte.xiaomitool.data.UserPreferences
import io.github.intelgigabyte.xiaomitool.data.UserPreferencesRepository
import io.github.intelgigabyte.xiaomitool.logging.AppLogger
import io.github.intelgigabyte.xiaomitool.logging.LogLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeepDiagnosticsState(
    val running: Boolean = false,
    val report: DeepDiagnosticsReport? = null,
    val error: String? = null,
)

data class MainUiState(
    val preferences: UserPreferences = UserPreferences(),
    val authState: AuthState = AuthState.Bypassed,
    val canEnterMainApp: Boolean = true,
    val deviceSnapshot: LocalDeviceSnapshot? = null,
    val adbState: AdbConnectionState = AdbConnectionState.Disconnected,
    val deepDiagnostics: DeepDiagnosticsState = DeepDiagnosticsState(),
    val lastLogExportPath: String? = null,
    val lastLogExportError: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val authGate: AuthGate,
    private val deviceInspector: LocalDeviceInspector,
    private val adbSession: AdbSessionRepository,
    private val deepDiagnosticsEngine: DeepAdbDiagnosticsEngine,
    private val logger: AppLogger,
) : ViewModel() {

    private val snapshotFlow = MutableStateFlow(deviceInspector.capture())
    private val deepRunMetaFlow = MutableStateFlow(false to (null as String?))
    private val exportStatus = MutableStateFlow<Pair<String?, String?>>(null to null)

    private val coreFlow = combine(
        preferencesRepository.preferences,
        authGate.authState,
        snapshotFlow,
    ) { prefs, authState, snapshot -> Triple(prefs, authState, snapshot) }

    private val deepDiagnosticsFlow = combine(
        deepDiagnosticsEngine.latestReport,
        deepRunMetaFlow,
    ) { latestReport, (running, err) ->
        DeepDiagnosticsState(
            running = running,
            report = latestReport,
            error = err,
        )
    }

    val uiState: StateFlow<MainUiState> = combine(
        coreFlow,
        adbSession.connectionState,
        deepDiagnosticsFlow,
        exportStatus,
    ) { (prefs, authState, snapshot), adbState, deepDiag, (exportPath, exportError) ->
        val allowed = !BuildConfig.AUTH_REQUIRED || authGate.canEnterMainApp(authState)
        MainUiState(
            preferences = prefs,
            authState = authState,
            canEnterMainApp = allowed,
            deviceSnapshot = snapshot,
            adbState = adbState,
            deepDiagnostics = deepDiag,
            lastLogExportPath = exportPath,
            lastLogExportError = exportError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(deviceSnapshot = snapshotFlow.value),
    )

    init {
        val snap = snapshotFlow.value
        logger.log(
            level = LogLevel.INFO,
            tag = "MainViewModel",
            message = "Initialized XiaomiTool China v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) on ${snap.manufacturer} ${snap.model} (${snap.osVersionLabel}/${snap.romVariant}) API ${snap.apiLevel}",
        )
    }

    fun refreshDiagnostics() {
        val snap = deviceInspector.capture()
        snapshotFlow.value = snap
        logger.log(
            level = LogLevel.INFO,
            tag = "Diagnostics",
            message = "Local probe: ROM=${snap.romVariant}, GMS=${snap.gmsProbe.installed}/${snap.gmsProbe.enabled}, AA=${snap.androidAutoProbe.installed}, WiFi=${snap.isWifiConnected}, GPS=${snap.isGpsEnabled}",
        )
    }

    fun runDeepAdbDiagnostics() {
        if (deepRunMetaFlow.value.first) return
        viewModelScope.launch {
            deepRunMetaFlow.value = true to null
            deepDiagnosticsEngine.runFullDiagnostics()
                .onSuccess { report ->
                    deepRunMetaFlow.value = false to null
                    refreshDiagnostics()
                    logger.log(LogLevel.INFO, "DeepDiagnostics", "Verdict=${report.feasibilityVerdict}, Strategy=${report.recommendedStrategy}")
                }
                .onFailure { err ->
                    val msg = err.message ?: err.javaClass.simpleName
                    deepRunMetaFlow.value = false to msg
                    logger.log(LogLevel.ERROR, "DeepDiagnostics", "Failed: $msg")
                }
        }
    }

    fun buildShareableDiagnosticsText(): String {
        val deep = deepDiagnosticsEngine.latestReport.value?.toShareableReport()
        val local = snapshotFlow.value.toPlainSummary()
        return if (deep != null) "$deep\n\n$local" else local
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
            logger.log(LogLevel.INFO, "Settings", "Theme mode changed to $mode")
        }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDynamicColor(enabled)
            logger.log(LogLevel.INFO, "Settings", "Dynamic color changed to $enabled")
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
            val locales = if (language.languageTag.isEmpty()) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(language.languageTag)
            }
            AppCompatDelegate.setApplicationLocales(locales)
            logger.log(LogLevel.INFO, "Settings", "Language changed to $language")
        }
    }

    fun exportDiagnosticsLog() {
        viewModelScope.launch {
            logger.log(LogLevel.INFO, "Export", buildShareableDiagnosticsText())
            logger.exportToFile()
                .onSuccess { file ->
                    exportStatus.value = file.absolutePath to null
                }
                .onFailure { err ->
                    exportStatus.value = null to (err.message ?: err.javaClass.simpleName)
                }
        }
    }
}
