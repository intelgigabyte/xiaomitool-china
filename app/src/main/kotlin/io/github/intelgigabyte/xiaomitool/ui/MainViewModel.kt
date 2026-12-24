package io.github.intelgigabyte.xiaomitool.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.intelgigabyte.xiaomitool.BuildConfig
import io.github.intelgigabyte.xiaomitool.core.auth.AuthGate
import io.github.intelgigabyte.xiaomitool.core.auth.AuthState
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

data class MainUiState(
    val preferences: UserPreferences = UserPreferences(),
    val authState: AuthState = AuthState.Bypassed,
    val canEnterMainApp: Boolean = true,
    val authRequiredFlag: Boolean = BuildConfig.AUTH_REQUIRED,
    val deviceSnapshot: LocalDeviceSnapshot? = null,
    val lastLogExportPath: String? = null,
    val lastLogExportError: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val authGate: AuthGate,
    private val deviceInspector: LocalDeviceInspector,
    private val logger: AppLogger,
) : ViewModel() {

    private val snapshotFlow = MutableStateFlow(deviceInspector.capture())
    private val exportStatus = MutableStateFlow<Pair<String?, String?>>(null to null)

    val uiState: StateFlow<MainUiState> = combine(
        preferencesRepository.preferences,
        authGate.authState,
        snapshotFlow,
        exportStatus,
    ) { prefs, authState, snapshot, (exportPath, exportError) ->
        val allowed = !BuildConfig.AUTH_REQUIRED || authGate.canEnterMainApp(authState)
        MainUiState(
            preferences = prefs,
            authState = authState,
            canEnterMainApp = allowed,
            authRequiredFlag = BuildConfig.AUTH_REQUIRED,
            deviceSnapshot = snapshot,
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
            message = "Initialized XiaomiTool China v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) on ${snap.manufacturer} ${snap.model} API ${snap.apiLevel}",
        )
    }

    fun refreshDiagnostics() {
        val snap = deviceInspector.capture()
        snapshotFlow.value = snap
        logger.log(
            level = LogLevel.INFO,
            tag = "Diagnostics",
            message = "Refreshed probe: GMS=${snap.gmsProbe.installed}/${snap.gmsProbe.enabled}, AA=${snap.androidAutoProbe.installed}, WiFi=${snap.isWifiConnected}, GPS=${snap.isGpsEnabled}",
        )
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
