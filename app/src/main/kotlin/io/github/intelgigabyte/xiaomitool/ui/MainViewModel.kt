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
    val lastLogExportPath: String? = null,
    val lastLogExportError: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val authGate: AuthGate,
    private val logger: AppLogger,
) : ViewModel() {

    private val exportStatus = MutableStateFlow<Pair<String?, String?>>(null to null)

    val uiState: StateFlow<MainUiState> = combine(
        preferencesRepository.preferences,
        authGate.authState,
        exportStatus,
    ) { prefs, authState, (exportPath, exportError) ->
        val allowed = !BuildConfig.AUTH_REQUIRED || authGate.canEnterMainApp(authState)
        MainUiState(
            preferences = prefs,
            authState = authState,
            canEnterMainApp = allowed,
            authRequiredFlag = BuildConfig.AUTH_REQUIRED,
            lastLogExportPath = exportPath,
            lastLogExportError = exportError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(),
    )

    init {
        logger.log(
            level = LogLevel.INFO,
            tag = "MainViewModel",
            message = "Initialized XiaomiTool China v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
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
