package io.github.intelgigabyte.xiaomitool

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.intelgigabyte.xiaomitool.ui.MainViewModel
import io.github.intelgigabyte.xiaomitool.ui.XiaomiToolRoot
import io.github.intelgigabyte.xiaomitool.ui.theme.XiaomiToolTheme

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: MainViewModel = hiltViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            XiaomiToolTheme(
                themeMode = uiState.preferences.themeMode,
                useDynamicColor = uiState.preferences.useDynamicColor,
            ) {
                XiaomiToolRoot(
                    uiState = uiState,
                    onSelectThemeMode = viewModel::setThemeMode,
                    onToggleDynamicColor = viewModel::setDynamicColor,
                    onSelectLanguage = viewModel::setLanguage,
                    onRefreshDiagnostics = viewModel::refreshDiagnostics,
                    onRunDeepAdbDiagnostics = viewModel::runDeepAdbDiagnostics,
                    onExportDiagnosticsLog = viewModel::exportDiagnosticsLog,
                    buildShareReport = viewModel::buildShareableDiagnosticsText,
                )
            }
        }
    }
}
