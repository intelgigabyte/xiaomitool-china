package io.github.intelgigabyte.xiaomitool.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.intelgigabyte.xiaomitool.R
import io.github.intelgigabyte.xiaomitool.data.AppLanguage
import io.github.intelgigabyte.xiaomitool.data.ThemeMode
import io.github.intelgigabyte.xiaomitool.feature.setup.SetupWizardScreen

private enum class TopDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    SETUP("setup", R.string.nav_setup, Icons.Filled.DirectionsCar),
    DIAGNOSTICS("diagnostics", R.string.nav_diagnostics, Icons.Filled.Build),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XiaomiToolRoot(
    uiState: MainUiState,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onExportDiagnosticsLog: () -> Unit,
) {
    if (!uiState.canEnterMainApp) {
        AuthGatePlaceholderScreen()
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
            )
        },
        bottomBar = {
            NavigationBar {
                TopDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = stringResource(destination.labelRes),
                            )
                        },
                        label = { Text(stringResource(destination.labelRes)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopDestination.SETUP.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopDestination.SETUP.route) {
                SetupWizardScreen()
            }
            composable(TopDestination.DIAGNOSTICS.route) {
                DiagnosticsScreen(
                    lastExportPath = uiState.lastLogExportPath,
                    lastExportError = uiState.lastLogExportError,
                    onExportLog = onExportDiagnosticsLog,
                )
            }
            composable(TopDestination.SETTINGS.route) {
                SettingsScreen(
                    preferences = uiState.preferences,
                    authRequired = uiState.authRequiredFlag,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleDynamicColor = onToggleDynamicColor,
                    onSelectLanguage = onSelectLanguage,
                )
            }
        }
    }
}

@Composable
private fun AuthGatePlaceholderScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.auth_gate_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = stringResource(R.string.auth_gate_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
