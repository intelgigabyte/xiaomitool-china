package io.github.intelgigabyte.xiaomitool.feature.setup

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.intelgigabyte.xiaomitool.core.adb.AdbCommandLog
import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import io.github.intelgigabyte.xiaomitool.core.adb.AdbPairingService
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import io.github.intelgigabyte.xiaomitool.core.adb.ShizukuPrivilegeBridge
import io.github.intelgigabyte.xiaomitool.core.adb.ShizukuStatus
import io.github.intelgigabyte.xiaomitool.core.installer.MicrogReleaseInstaller
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Emerald = Color(0xFF10B981)
private val Amber = Color(0xFFF59E0B)
private val Coral = Color(0xFFEF4444)

private enum class StepBadgeTone {
    DONE,
    ACTION,
    BLOCKED,
    LOCKED,
}

@Composable
fun SetupWizardScreen(
    modifier: Modifier = Modifier,
    viewModel: SetupWizardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onScreenResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        AdbPairingService.start(context)
        openWirelessDebuggingSettings(context)
    }

    val apkPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.stageLocalApks(uris)
        }
    }

    val exportLogTxtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportLogsToTxtUri(uri)
        }
    }

    var wirelessAdbExpanded by rememberSaveable { mutableStateOf(false) }
    var manualPairExpanded by rememberSaveable { mutableStateOf(false) }
    var batchExpanded by rememberSaveable { mutableStateOf(false) }
    var installerExpanded by rememberSaveable { mutableStateOf(false) }
    var consoleExpanded by rememberSaveable { mutableStateOf(false) }
    var showRollbackDialog by remember { mutableStateOf(false) }

    if (showRollbackDialog) {
        AlertDialog(
            onDismissRequest = { showRollbackDialog = false },
            title = { Text(stringResource(R.string.cc_rollback_title)) },
            text = { Text(stringResource(R.string.cc_rollback_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRollbackDialog = false
                        viewModel.rollbackChanges()
                    },
                ) {
                    Text(stringResource(R.string.cc_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRollbackDialog = false }) {
                    Text(stringResource(R.string.cc_cancel))
                }
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Step 1: Non-Root System Privilege — Shizuku (1-Tap) or Wireless ADB
        Step1PrivilegeCard(
            state = state,
            wirelessAdbExpanded = wirelessAdbExpanded,
            onToggleWirelessAdb = { wirelessAdbExpanded = !wirelessAdbExpanded },
            manualPairExpanded = manualPairExpanded,
            onToggleManualPair = { manualPairExpanded = !manualPairExpanded },
            onRefresh = viewModel::onScreenResumed,
            onReVerify = viewModel::runVerificationOnly,
            onConnectShizuku = viewModel::connectWithShizuku,
            onOpenShizukuApp = { openShizukuManagerApp(context) },
            onDownloadShizuku = { openExternalUrl(context, ShizukuPrivilegeBridge.SHIZUKU_DOWNLOAD_URL) },
            onToggleShizukuWatchdog = viewModel::toggleShizukuFcmGuard,
            onPairNotification = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    AdbPairingService.start(context)
                    openWirelessDebuggingSettings(context)
                }
            },
            onAutoConnect = viewModel::autoConnectAdb,
            onDisconnect = viewModel::disconnectPrivilege,
            onPairManual = viewModel::pairManually,
            onConnectManual = viewModel::connectManually,
            onOpenDevOptions = { launchSettingsAction(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
            onOpenWirelessDebug = { openWirelessDebuggingSettings(context) },
        )

        if (state.isBusy) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(16.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = state.busyMessage.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        state.feedbackMessage?.let { msg -> StatusBanner(msg, isError = false) }
        state.errorMessage?.let { err -> StatusBanner(err, isError = true) }

        // Step 2: Unblock HyperOS China FCM & Core Play (Millet / Greezer / Port 5228)
        Step2HyperOsFcmUnblockCard(
            state = state,
            onUnblockFcm = viewModel::runUnblockFcmAndCorePlay,
            onOpenGoogleBasicSettings = { openXiaomiGoogleServicesSettings(context) },
            onOpenPlayStore = { openPlayStoreHome(context) },
        )

        // Step 3: microG Alternative Framework (`microg/GmsCore`)
        Step3MicrogCard(
            state = state,
            onInstallMicrog = viewModel::runInstallAndConfigureMicrog,
            onOpenMicrogSettings = viewModel::launchMicrogSettings,
        )

        // Step 4: Deep Non-Root Android Auto System Injection (Role Overlay + Stubs + Play Origin + CDM + Perms)
        Step4DeepAndroidAutoCard(
            state = state,
            onSelectCarMac = viewModel::selectCarBluetoothMac,
            onInjectDeepAa = viewModel::runDeepAndroidAutoInjection,
            onUnlockCarApps = viewModel::runUnlockSideloadedCarApps,
            onOpenPlayStoreAa = { openAndroidAutoStore(context) },
            onLaunchAa = viewModel::launchAndroidAuto,
            onResetHandshake = viewModel::runResetUsbCarHandshake,
            onCleanDualApps = viewModel::runCleanDualAppsUser999,
            onOpenAutostart = { openXiaomiAutostartSettings(context) },
            onShareReport = {
                state.deepReport?.let { shareTextReport(context, it.toShareableReport()) }
            },
            onRequestRollback = { showRollbackDialog = true },
        )

        // Collapsible Last Command Batch details
        state.lastActionReport?.let { batch ->
            CollapsibleBatchCard(
                report = batch,
                expanded = batchExpanded,
                onToggle = { batchExpanded = !batchExpanded },
            )
        }

        // Collapsible Local APK / Split-APK Installer
        AdvancedLocalInstallerCard(
            state = state,
            expanded = installerExpanded,
            onToggle = { installerExpanded = !installerExpanded },
            onPickApks = { apkPickerLauncher.launch(arrayOf("*/*")) },
            onInstallViaAdb = viewModel::installStagedApks,
        )

        // Collapsible Live Shizuku / ADB Console
        AdbConsoleCard(
            logs = state.commandLogs,
            hasExportableData = state.commandLogs.isNotEmpty() || state.lastActionReport != null,
            expanded = consoleExpanded,
            onToggle = { consoleExpanded = !consoleExpanded },
            onExportTxt = {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                exportLogTxtLauncher.launch("xiaomitool-adb-shizuku-$stamp.txt")
            },
            onClear = viewModel::clearLogs,
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun Step1PrivilegeCard(
    state: ControlCenterUiState,
    wirelessAdbExpanded: Boolean,
    onToggleWirelessAdb: () -> Unit,
    manualPairExpanded: Boolean,
    onToggleManualPair: () -> Unit,
    onRefresh: () -> Unit,
    onReVerify: () -> Unit,
    onConnectShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onDownloadShizuku: () -> Unit,
    onToggleShizukuWatchdog: (Boolean) -> Unit,
    onPairNotification: () -> Unit,
    onAutoConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPairManual: (String, String, String) -> Unit,
    onConnectManual: (String, String) -> Unit,
    onOpenDevOptions: () -> Unit,
    onOpenWirelessDebug: () -> Unit,
) {
    val readiness = state.localReadiness
    var host by rememberSaveable { mutableStateOf(readiness.localWifiIp) }
    var hostEditedByUser by rememberSaveable { mutableStateOf(false) }
    var port by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(readiness.localWifiIp) {
        if (!hostEditedByUser && readiness.localWifiIp.isNotBlank()) {
            host = readiness.localWifiIp
        }
    }

    val adbState = state.adbState
    LaunchedEffect(adbState) {
        if (adbState is AdbConnectionState.PairingFound) {
            if (!hostEditedByUser) host = adbState.host
            if (port.isBlank()) port = adbState.port.toString()
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            // Gradient Device Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFFFF6900), Color(0xFFD94600))))
                    .padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(color = Color.White.copy(alpha = 0.22f), shape = RoundedCornerShape(50)) {
                            Text(
                                text = "NO-ROOT · IP ${readiness.localWifiIp}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        val adbLabel = when (val s = state.adbState) {
                            is AdbConnectionState.Connected -> {
                                if (s.backend == PrivilegeBackend.SHIZUKU_BINDER) {
                                    stringResource(R.string.cc_shizuku_connected, s.shellUid)
                                } else {
                                    stringResource(R.string.cc_adb_connected, s.shellUid)
                                }
                            }
                            is AdbConnectionState.PairingFound -> stringResource(R.string.cc_adb_pairing_found, s.port)
                            AdbConnectionState.PairingListening -> stringResource(R.string.cc_adb_listening)
                            AdbConnectionState.Connecting -> stringResource(R.string.cc_adb_connecting)
                            is AdbConnectionState.Error -> stringResource(R.string.cc_adb_error)
                            AdbConnectionState.Disconnected -> stringResource(R.string.cc_adb_disconnected)
                        }
                        val adbBg = when (state.adbState) {
                            is AdbConnectionState.Connected -> Emerald
                            is AdbConnectionState.Error -> Coral
                            is AdbConnectionState.PairingFound -> Emerald.copy(alpha = 0.85f)
                            else -> Color.Black.copy(alpha = 0.28f)
                        }

                        Surface(color = adbBg, shape = RoundedCornerShape(50)) {
                            Text(
                                text = adbLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Text(
                        text = "${readiness.manufacturer} ${readiness.model}".trim().ifBlank { stringResource(R.string.cc_title) },
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
                    Text(
                        text = "${readiness.osVersionLabel} (${readiness.romVariant}) · Android ${readiness.androidRelease} (API ${readiness.apiLevel})",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.92f),
                    )
                }
            }

            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepHeaderTitle(
                        stepNumber = "1",
                        title = stringResource(R.string.cc_step1_title),
                        badgeText = stringResource(
                            if (state.isPrivilegeConnected) R.string.cc_status_verified else R.string.cc_status_action,
                        ),
                        tone = if (state.isPrivilegeConnected) StepBadgeTone.DONE else StepBadgeTone.ACTION,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalIconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cc_btn_refresh),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Shizuku Primary Box
                ShizukuBridgePanel(
                    state = state,
                    onConnectShizuku = onConnectShizuku,
                    onOpenShizukuApp = onOpenShizukuApp,
                    onDownloadShizuku = onDownloadShizuku,
                    onToggleWatchdog = onToggleShizukuWatchdog,
                )

                val connected = state.adbState as? AdbConnectionState.Connected
                if (connected != null) {
                    Surface(
                        color = Emerald.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Emerald.copy(alpha = 0.35f)),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val modeName = if (connected.backend == PrivilegeBackend.SHIZUKU_BINDER) {
                                "Shizuku Binder"
                            } else {
                                "${connected.host}:${connected.port}"
                            }
                            Text(
                                text = stringResource(R.string.cc_step1_connected_summary, modeName, connected.shellUid),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (state.deepReport?.xiaomiSecuritySettingsEnabled == false) {
                                Text(
                                    text = stringResource(R.string.cc_xiaomi_security_blocked_warn),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Coral,
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onReVerify,
                            enabled = !state.isBusy,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.cc_btn_reverify), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = !state.isBusy,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.LinkOff, null, modifier = Modifier.size(16.dp))
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenDevOptions,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_dev), maxLines = 1)
                    }
                } else {
                    // Built-in Wireless ADB (always available when Shizuku isn't installed/running)
                    val showWirelessDirect = state.shizukuStatus is ShizukuStatus.NotInstalled ||
                        state.shizukuStatus is ShizukuStatus.InstalledNotRunning ||
                        wirelessAdbExpanded

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleWirelessAdb)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.cc_wireless_adb_section_toggle),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            if (showWirelessDirect) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }

                    AnimatedVisibility(visible = showWirelessDirect) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                ToggleStatusChip(stringResource(R.string.cc_toggle_wifi), readiness.wifiConnected, Modifier.weight(1f))
                                ToggleStatusChip(stringResource(R.string.cc_toggle_dev), readiness.devOptionsEnabled, Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                ToggleStatusChip(stringResource(R.string.cc_toggle_usb), readiness.usbDebuggingEnabled, Modifier.weight(1f))
                                ToggleStatusChip(stringResource(R.string.cc_toggle_wifi_dbg), readiness.wirelessDebuggingEnabled, Modifier.weight(1f))
                            }

                            Surface(color = Amber.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
                                Text(
                                    text = stringResource(R.string.cc_xiaomi_security_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }

                            Button(
                                onClick = onPairNotification,
                                enabled = !state.isBusy,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 12.dp),
                            ) {
                                Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.cc_btn_pair_adb))
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                FilledTonalButton(
                                    onClick = onAutoConnect,
                                    enabled = !state.isBusy,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Link, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.cc_btn_auto_connect), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = if (readiness.devOptionsEnabled) onOpenWirelessDebug else onOpenDevOptions,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (readiness.devOptionsEnabled) R.string.cc_btn_open_wireless_dbg else R.string.cc_btn_open_dev,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onToggleManualPair)
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.cc_manual_pair_toggle),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Icon(
                                    if (manualPairExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }

                            AnimatedVisibility(visible = manualPairExpanded) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = stringResource(R.string.cc_manual_pair_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = host,
                                            onValueChange = {
                                                host = it
                                                hostEditedByUser = true
                                            },
                                            label = { Text(stringResource(R.string.cc_host_label)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1.35f),
                                        )
                                        OutlinedTextField(
                                            value = port,
                                            onValueChange = { port = it.filter { c -> c.isDigit() } },
                                            label = { Text(stringResource(R.string.cc_port_label)) },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    OutlinedTextField(
                                        value = code,
                                        onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                                        label = { Text(stringResource(R.string.cc_code_label)) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            onClick = { onPairManual(host, port, code) },
                                            enabled = !state.isBusy && port.isNotBlank() && code.length == 6,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(stringResource(R.string.cc_btn_pair), maxLines = 1)
                                        }
                                        OutlinedButton(
                                            onClick = { onConnectManual(host, port) },
                                            enabled = !state.isBusy && port.isNotBlank(),
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(12.dp),
                                        ) {
                                            Text(stringResource(R.string.cc_btn_connect), maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShizukuBridgePanel(
    state: ControlCenterUiState,
    onConnectShizuku: () -> Unit,
    onOpenShizukuApp: () -> Unit,
    onDownloadShizuku: () -> Unit,
    onToggleWatchdog: (Boolean) -> Unit,
) {
    val shizuku = state.shizukuStatus
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.cc_shizuku_panel_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
            }

            when (shizuku) {
                is ShizukuStatus.Bound -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.cc_shizuku_watchdog_title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = stringResource(R.string.cc_shizuku_watchdog_desc, shizuku.guardRepairCount),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = shizuku.fcmGuardActive,
                            onCheckedChange = onToggleWatchdog,
                            enabled = !state.isBusy,
                        )
                    }
                }
                is ShizukuStatus.ReadyToBind, ShizukuStatus.PermissionRequired -> {
                    Text(
                        text = stringResource(R.string.cc_shizuku_ready_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = onConnectShizuku,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_connect_shizuku))
                    }
                }
                ShizukuStatus.InstalledNotRunning -> {
                    Text(
                        text = stringResource(R.string.cc_shizuku_not_running_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onOpenShizukuApp,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_open_shizuku))
                    }
                }
                ShizukuStatus.NotInstalled -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.cc_shizuku_missing_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onDownloadShizuku,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(stringResource(R.string.cc_btn_get_shizuku), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Step2HyperOsFcmUnblockCard(
    state: ControlCenterUiState,
    onUnblockFcm: () -> Unit,
    onOpenGoogleBasicSettings: () -> Unit,
    onOpenPlayStore: () -> Unit,
) {
    val report = state.deepReport
    val unblocked = state.isHyperOsFcmReady
    val badgeTone = when {
        unblocked -> StepBadgeTone.DONE
        state.isPrivilegeConnected -> StepBadgeTone.ACTION
        else -> StepBadgeTone.LOCKED
    }
    val badgeText = when {
        unblocked -> stringResource(R.string.cc_badge_fcm_unblocked)
        else -> stringResource(R.string.cc_badge_fcm_frozen)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StepHeaderTitle(
                stepNumber = "2",
                title = stringResource(R.string.cc_step2_title),
                badgeText = badgeText,
                tone = badgeTone,
            )

            Text(
                text = stringResource(R.string.cc_step2_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (report != null) {
                val gmsExempt = report.milletExemptPackages.contains("com.google.android.gms")
                val aaExempt = report.milletExemptPackages.contains(XiaomiSetupEngine.ANDROID_AUTO_PKG)
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "CN Flags  : ${report.cnRestrictionFeatures.joinToString().ifBlank { "none" }}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                        Text(
                            text = "Millet    : GMS=${yn(gmsExempt)} · AA=${yn(aaExempt)} · GreezerLim=${report.greezerGmsLimitEnabled ?: "off"}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (gmsExempt && report.greezerGmsLimitEnabled != true) Emerald else Amber,
                        )
                        Text(
                            text = "FCM 5228  : ${if (report.fcmStatus.connected) "CONNECTED" else "BLOCKED/IDLE"} (${report.fcmStatus.endpointSummary})",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = if (report.fcmStatus.connected) Emerald else Amber,
                        )
                    }
                }
            }

            Button(
                onClick = onUnblockFcm,
                enabled = state.isPrivilegeConnected && !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
            ) {
                Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cc_step2_btn_unblock))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onOpenGoogleBasicSettings,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(stringResource(R.string.cc_btn_open_google_basic), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onOpenPlayStore,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.cc_step2_btn_open_play), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Step3MicrogCard(
    state: ControlCenterUiState,
    onInstallMicrog: () -> Unit,
    onOpenMicrogSettings: () -> Unit,
) {
    val microgInstalled = state.isMicrogReady
    val badgeTone = when {
        microgInstalled -> StepBadgeTone.DONE
        state.isPrivilegeConnected -> StepBadgeTone.ACTION
        else -> StepBadgeTone.LOCKED
    }
    val badgeText = if (microgInstalled) {
        stringResource(R.string.cc_badge_microg_installed)
    } else {
        stringResource(R.string.cc_badge_microg_optional)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StepHeaderTitle(
                stepNumber = "3",
                title = stringResource(R.string.cc_step3_microg_title),
                badgeText = badgeText,
                tone = badgeTone,
            )

            Text(
                text = stringResource(R.string.cc_step3_microg_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            state.deepReport?.let { rep ->
                if (rep.isMicrogInstalled) {
                    val activePkg = rep.activeMicrogPackage ?: MicrogReleaseInstaller.XIAOMI_MICROG_PKG
                    val activeVer = rep.microgStatus.versionName ?: rep.gmsStatus.versionName ?: "installed"
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = "$activePkg v$activeVer · Millet=${yn(rep.milletExemptPackages.contains(activePkg))}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = onInstallMicrog,
                enabled = state.isPrivilegeConnected && !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 12.dp, horizontal = 14.dp),
            ) {
                Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cc_step3_btn_install_microg), maxLines = 1)
            }

            if (microgInstalled) {
                OutlinedButton(
                    onClick = onOpenMicrogSettings,
                    enabled = state.isPrivilegeConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.cc_step3_btn_open_microg), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Step4DeepAndroidAutoCard(
    state: ControlCenterUiState,
    onSelectCarMac: (String) -> Unit,
    onInjectDeepAa: () -> Unit,
    onUnlockCarApps: () -> Unit,
    onOpenPlayStoreAa: () -> Unit,
    onLaunchAa: () -> Unit,
    onResetHandshake: () -> Unit,
    onCleanDualApps: () -> Unit,
    onOpenAutostart: () -> Unit,
    onShareReport: () -> Unit,
    onRequestRollback: () -> Unit,
) {
    val report = state.deepReport
    val aaInstalled = state.isAndroidAutoInstalled
    val aaPermitted = state.isAndroidAutoFullyPermitted

    val badgeTone = when {
        aaPermitted -> StepBadgeTone.DONE
        aaInstalled -> StepBadgeTone.ACTION
        else -> StepBadgeTone.LOCKED
    }
    val badgeText = when {
        aaPermitted -> stringResource(R.string.cc_status_verified)
        aaInstalled -> stringResource(R.string.cc_status_action)
        else -> stringResource(R.string.cc_badge_aa_not_installed)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StepHeaderTitle(
                stepNumber = "4",
                title = stringResource(R.string.cc_step4_aa_title),
                badgeText = badgeText,
                tone = badgeTone,
            )

            if (!aaInstalled) {
                Text(
                    text = stringResource(R.string.cc_step4_install_first_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onOpenPlayStoreAa,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cc_btn_install_aa_store))
                }
            } else {
                Text(
                    text = stringResource(R.string.cc_step4_deep_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (report != null) {
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "AA v${report.androidAutoStatus.versionName ?: "—"} · Perms=${report.aaGrantedPermissionsCount}/${report.aaExpectedPermissionsCount} · Origin=${report.androidAutoStatus.installerPackageName ?: "none"}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                            Text(
                                text = "USB AOA (FirstActivity): ${if (report.aaUsbAccessoryHandlerActive) "ACTIVE" else "DISABLED"} · BG10021=${yn(report.aaMiuiBackgroundStartAllowed)} · 5277=${if (report.aaHeadUnitServerListening) "ON" else "OFF"}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (report.aaUsbAccessoryHandlerActive) Emerald else Coral,
                            )
                            Text(
                                text = "TTS=${yn(report.speechServicesInstalled)} · Search=${yn(report.googleSearchInstalled)} · BG=${yn(report.aaBackgroundAllowed)} · Doze=${yn(report.aaDozeWhitelisted)} · Millet=${yn(report.milletExemptPackages.contains(XiaomiSetupEngine.ANDROID_AUTO_PKG))}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                            Text(
                                text = "Projection Mode: ${if (report.isAutomotiveRoleHeld) "SYSTEM ROLE GRANTED" else "PHENOTYPE CDM BYPASS"}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = if (report.isAutomotiveRoleHeld || report.aaUsbAccessoryHandlerActive) Emerald else Amber,
                            )
                        }
                    }

                    Surface(color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f), shape = RoundedCornerShape(12.dp)) {
                        Text(
                            text = stringResource(R.string.cc_step4_headunit_guide),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(11.dp),
                        )
                    }

                    if (report.sideloadedCarAppsToRebind.isNotEmpty()) {
                        Surface(color = Amber.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(
                                        R.string.cc_step4_car_apps_hint,
                                        report.sideloadedCarAppsToRebind.size,
                                        report.sideloadedCarAppsToRebind.joinToString(", "),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    onClick = onUnlockCarApps,
                                    enabled = state.isPrivilegeConnected && !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.cc_btn_unlock_car_apps))
                                }
                            }
                        }
                    }

                    // Paired Car Bluetooth Selector for CompanionDeviceManager automotive association
                    if (report.bondedBluetoothDevices.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Rounded.Bluetooth, null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = stringResource(R.string.cc_car_bt_pick_label),
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                report.bondedBluetoothDevices.forEach { bt ->
                                    FilterChip(
                                        selected = state.selectedCarBluetoothMac == bt.macAddress,
                                        onClick = { onSelectCarMac(bt.macAddress) },
                                        label = { Text("${bt.name} (${bt.macAddress.takeLast(5)})", maxLines = 1) },
                                    )
                                }
                            }
                        }
                    }

                    if (report.hasDualAppsConflict) {
                        Surface(color = Coral.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.cc_step4_dual_apps_warn),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Coral,
                                )
                                OutlinedButton(
                                    onClick = onCleanDualApps,
                                    enabled = state.isPrivilegeConnected && !state.isBusy,
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Icon(Icons.Rounded.CleaningServices, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.cc_btn_clean_dual_apps))
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onInjectDeepAa,
                    enabled = state.isPrivilegeConnected && !state.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                ) {
                    Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cc_step4_btn_inject_aa))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = onLaunchAa,
                        enabled = state.isPrivilegeConnected && !state.isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_open_aa), maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onResetHandshake,
                        enabled = state.isPrivilegeConnected && !state.isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_reset_usb), maxLines = 1)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onOpenAutostart,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_autostart), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (report != null) {
                        OutlinedButton(
                            onClick = onShareReport,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Share, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.cc_btn_share_report), maxLines = 1)
                        }
                    }
                }
            }

            if (state.isPrivilegeConnected) {
                TextButton(
                    onClick = onRequestRollback,
                    enabled = !state.isBusy,
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.cc_btn_rollback))
                }
            }
        }
    }
}

@Composable
private fun StepHeaderTitle(
    stepNumber: String,
    title: String,
    badgeText: String,
    tone: StepBadgeTone,
    modifier: Modifier = Modifier,
) {
    val badgeColor = when (tone) {
        StepBadgeTone.DONE -> Emerald
        StepBadgeTone.ACTION -> Amber
        StepBadgeTone.BLOCKED -> Coral
        StepBadgeTone.LOCKED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stepNumber,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        Surface(color = badgeColor.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
            Text(
                text = badgeText,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CollapsibleBatchCard(
    report: BatchActionReport,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.cc_last_commands_toggle, report.successCount, report.requiredTotalCount),
                    style = MaterialTheme.typography.titleSmall,
                )
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    report.results.forEach { item ->
                        val color = when (item.status) {
                            CommandItemStatus.SUCCESS -> Emerald
                            CommandItemStatus.SYSTEM_RESTRICTED -> Amber
                            else -> Coral
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 5.dp)
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                            Column {
                                Text(item.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                if (item.status != CommandItemStatus.SUCCESS) {
                                    Text(
                                        text = item.detail,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = color,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdvancedLocalInstallerCard(
    state: ControlCenterUiState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPickApks: () -> Unit,
    onInstallViaAdb: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.cc_adv_installer_toggle), style = MaterialTheme.typography.titleSmall)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.cc_adv_installer_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilledTonalButton(
                        onClick = onPickApks,
                        enabled = !state.isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.cc_adv_pick_apk))
                    }
                    if (state.stagedApks.isNotEmpty()) {
                        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.stagedApks.forEach { apk ->
                                    Column {
                                        Text("${apk.displayName} (${apk.sizeBytes / 1024} KB)", style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            text = if (apk.isKnownGoogleSigner) stringResource(R.string.cc_signer_google) else stringResource(R.string.cc_signer_other),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (apk.isKnownGoogleSigner) Emerald else Amber,
                                        )
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = onInstallViaAdb,
                            enabled = state.isPrivilegeConnected && !state.isBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.cc_adv_install_adb))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdbConsoleCard(
    logs: List<AdbCommandLog>,
    hasExportableData: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onExportTxt: () -> Unit,
    onClear: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.cc_console_title, logs.size),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onExportTxt,
                    enabled = hasExportableData,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Download, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.cc_console_export_txt), style = MaterialTheme.typography.labelSmall)
                }
                if (logs.isNotEmpty() && expanded) {
                    TextButton(onClick = onClear) {
                        Text(stringResource(R.string.cc_console_clear))
                    }
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF0E131D))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (logs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.cc_console_empty),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color(0xFF9CA3AF),
                        )
                    } else {
                        logs.takeLast(25).reversed().forEach { log ->
                            val statusColor = if (log.exitCode == 0) Emerald else Coral
                            Column {
                                Text(
                                    text = "$ ${log.command}  [exit=${log.exitCode}]",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = statusColor,
                                )
                                if (log.outputPreview.isNotBlank()) {
                                    Text(
                                        text = log.outputPreview,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = Color(0xFFE5E7EB),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleStatusChip(label: String, enabled: Boolean, modifier: Modifier = Modifier) {
    val tint = if (enabled) Emerald else Amber
    Surface(
        modifier = modifier,
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                text = stringResource(if (enabled) R.string.cc_state_on else R.string.cc_state_off),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
        }
    }
}

@Composable
private fun StatusBanner(text: String, isError: Boolean) {
    val tint = if (isError) Coral else Emerald
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
            Text(text = text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun yn(flag: Boolean): String = if (flag) "OK" else "NO"

private fun openShizukuManagerApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(ShizukuPrivilegeBridge.SHIZUKU_MANAGER_PKG)
    if (launch != null && runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
        return
    }
    openExternalUrl(context, ShizukuPrivilegeBridge.SHIZUKU_DOWNLOAD_URL)
}

private fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun launchSettingsAction(context: Context, action: String) {
    val ok = runCatching {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    if (!ok) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private fun openWirelessDebuggingSettings(context: Context) {
    val ok = runCatching {
        context.startActivity(
            Intent("android.settings.WIFI_DEBUGGING_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
    if (!ok) {
        launchSettingsAction(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
    }
}

private fun openXiaomiGoogleServicesSettings(context: Context) {
    val candidates = listOf(
        Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.accounts.MiuiAccountSettings")),
        Intent(Settings.ACTION_SYNC_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private fun openXiaomiAutostartSettings(context: Context) {
    val candidates = listOf(
        Intent().setComponent(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        ),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${XiaomiSetupEngine.ANDROID_AUTO_PKG}")),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private fun openPlayStoreHome(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage("com.android.vending")
    if (launch != null && runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
        return
    }
    openExternalUrl(context, "https://play.google.com/store")
}

private fun openAndroidAutoStore(context: Context) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${XiaomiSetupEngine.ANDROID_AUTO_PKG}"))
    if (!runCatching { context.startActivity(market.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
        openExternalUrl(context, "https://play.google.com/store/apps/details?id=${XiaomiSetupEngine.ANDROID_AUTO_PKG}")
    }
}

private fun shareTextReport(context: Context, report: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "XiaomiTool China Deep System Report")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, "Share System Report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
