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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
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
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import io.github.intelgigabyte.xiaomitool.core.diagnostics.AaFeasibilityVerdict
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport

private val Emerald = Color(0xFF10B981)
private val Amber = Color(0xFFF59E0B)
private val Coral = Color(0xFFEF4444)

private enum class MatrixStatus {
    VERIFIED,
    NEEDS_ACTION,
    BLOCKED,
    PENDING,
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
                viewModel.refreshLocalReadiness()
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
        // Card 1: Device & Wireless ADB Control Card
        DeviceAndAdbCard(
            state = state,
            manualPairExpanded = manualPairExpanded,
            onToggleManualPair = { manualPairExpanded = !manualPairExpanded },
            onRefresh = viewModel::refreshLocalReadiness,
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
            onDisconnect = viewModel::disconnectAdb,
            onPairManual = viewModel::pairManually,
            onConnectManual = viewModel::connectManually,
            onOpenDevOptions = { launchSettingsAction(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
            onOpenGoogleBasic = { openXiaomiGoogleServicesSettings(context) },
            onOpenAutostart = { openXiaomiAutostartSettings(context) },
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

        // Card 2: One-Tap Configure & Launch Card
        OneTapConfigureCard(
            state = state,
            onAutoConfigure = viewModel::runOneTapAutoConfigure,
            onReVerify = viewModel::runVerificationOnly,
            onLaunchAa = viewModel::launchAndroidAuto,
            onOpenPlayStoreAa = { openAndroidAutoStore(context) },
        )

        // Card 3: Live Verified System Matrix Card
        VerifiedSystemMatrixCard(
            state = state,
            onReVerify = viewModel::runVerificationOnly,
        )

        // Card 4: Error 22 Technical Verdict & Alternatives Card (shown when relevant)
        val report = state.deepReport
        if (report != null && report.feasibilityVerdict != AaFeasibilityVerdict.FULL_PRIVILEGED_READY) {
            Error22VerdictCard(
                report = report,
                adbConnected = state.isAdbConnected,
                isBusy = state.isBusy,
                onOpenCarWith = {
                    if (state.isAdbConnected) viewModel.launchCarWith() else openCarWithDirect(context)
                },
                onShareReport = { shareTextReport(context, report.toShareableReport()) },
                onRequestRollback = { showRollbackDialog = true },
            )
        }

        // Collapsible Last Command Batch details
        state.lastActionReport?.let { batch ->
            CollapsibleBatchCard(
                report = batch,
                expanded = batchExpanded,
                onToggle = { batchExpanded = !batchExpanded },
            )
        }

        // Card 5 (collapsible): Optional Advanced Local APK Installer
        AdvancedLocalInstallerCard(
            state = state,
            expanded = installerExpanded,
            onToggle = { installerExpanded = !installerExpanded },
            onPickApks = { apkPickerLauncher.launch(arrayOf("*/*")) },
            onInstallViaAdb = viewModel::installStagedApks,
        )

        // Live ADB Console Drawer
        AdbConsoleCard(
            logs = state.commandLogs,
            expanded = consoleExpanded,
            onToggle = { consoleExpanded = !consoleExpanded },
            onClear = viewModel::clearLogs,
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun DeviceAndAdbCard(
    state: ControlCenterUiState,
    manualPairExpanded: Boolean,
    onToggleManualPair: () -> Unit,
    onRefresh: () -> Unit,
    onPairNotification: () -> Unit,
    onAutoConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onPairManual: (String, String, String) -> Unit,
    onConnectManual: (String, String) -> Unit,
    onOpenDevOptions: () -> Unit,
    onOpenGoogleBasic: () -> Unit,
    onOpenAutostart: () -> Unit,
) {
    val readiness = state.localReadiness
    var host by rememberSaveable { mutableStateOf("127.0.0.1") }
    var port by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            // Gradient Header Strip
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
                                text = stringResource(R.string.cc_badge_noroot),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        val adbLabel = when (val s = state.adbState) {
                            is AdbConnectionState.Connected -> stringResource(R.string.cc_adb_connected, s.shellUid)
                            is AdbConnectionState.PairingFound -> stringResource(R.string.cc_adb_pairing_found, s.port)
                            AdbConnectionState.PairingListening -> stringResource(R.string.cc_adb_listening)
                            AdbConnectionState.Connecting -> stringResource(R.string.cc_adb_connecting)
                            is AdbConnectionState.Error -> stringResource(R.string.cc_adb_error)
                            AdbConnectionState.Disconnected -> stringResource(R.string.cc_adb_disconnected)
                        }
                        val adbBg = when (state.adbState) {
                            is AdbConnectionState.Connected -> Emerald
                            is AdbConnectionState.Error -> Coral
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
                    Text(
                        text = stringResource(R.string.cc_card_connection_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    FilledTonalIconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cc_btn_refresh),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // 2x2 Toggle Status Pills
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ToggleStatusChip(stringResource(R.string.cc_toggle_dev), readiness.devOptionsEnabled, Modifier.weight(1f))
                    ToggleStatusChip(stringResource(R.string.cc_toggle_usb), readiness.usbDebuggingEnabled, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ToggleStatusChip(stringResource(R.string.cc_toggle_wifi_dbg), readiness.wirelessDebuggingEnabled, Modifier.weight(1f))
                    ToggleStatusChip(stringResource(R.string.cc_toggle_wifi), readiness.wifiConnected, Modifier.weight(1f))
                }

                Surface(color = Amber.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = stringResource(R.string.cc_xiaomi_security_hint),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }

                // Primary ADB pairing buttons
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
                    if (state.isAdbConnected) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = !state.isBusy,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.LinkOff, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Quick HyperOS Settings shortcuts
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onOpenDevOptions,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_dev), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenGoogleBasic,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_google_basic), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onOpenAutostart,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_autostart), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                // Collapsible Split-Screen Manual Pair
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleManualPair)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.cc_manual_pair_toggle),
                        style = MaterialTheme.typography.labelLarge,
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
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = host,
                                onValueChange = { host = it },
                                label = { Text(stringResource(R.string.cc_host_label)) },
                                singleLine = true,
                                modifier = Modifier.weight(1.3f),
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

@Composable
private fun OneTapConfigureCard(
    state: ControlCenterUiState,
    onAutoConfigure: () -> Unit,
    onReVerify: () -> Unit,
    onLaunchAa: () -> Unit,
    onOpenPlayStoreAa: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.cc_card_actions_title), style = MaterialTheme.typography.titleMedium)
            }
            Text(
                text = stringResource(R.string.cc_card_actions_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!state.isAdbConnected) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        text = stringResource(R.string.cc_need_adb_prompt),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Button(
                onClick = onAutoConfigure,
                enabled = state.isAdbConnected && !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cc_btn_auto_configure))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onReVerify,
                    enabled = state.isAdbConnected && !state.isBusy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.cc_btn_reverify), maxLines = 1)
                }

                if (state.isAndroidAutoReadyForAction) {
                    FilledTonalButton(
                        onClick = onLaunchAa,
                        enabled = state.isAdbConnected && !state.isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_open_aa), maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenPlayStoreAa,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.cc_btn_install_aa_store), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun VerifiedSystemMatrixCard(
    state: ControlCenterUiState,
    onReVerify: () -> Unit,
) {
    val report = state.deepReport

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.cc_card_matrix_title), style = MaterialTheme.typography.titleMedium)
                if (state.isAdbConnected) {
                    TextButton(onClick = onReVerify, enabled = !state.isBusy) {
                        Text(stringResource(R.string.cc_btn_reverify))
                    }
                }
            }

            if (report == null) {
                Text(
                    text = stringResource(R.string.cc_matrix_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                MatrixRow(
                    title = stringResource(R.string.cc_row_adb),
                    detail = "uid=${report.shellUid} · ${report.hyperOsVersion}",
                    status = if (report.shellUid == 2000 || report.shellUid == 0) MatrixStatus.VERIFIED else MatrixStatus.NEEDS_ACTION,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                MatrixRow(
                    title = stringResource(R.string.cc_row_gms),
                    detail = "v${report.gmsStatus.versionName ?: "?"} · sys=${report.gmsStatus.isSystem} priv=${report.gmsStatus.isPrivileged} on=${report.gmsStatus.isEnabled}",
                    status = when {
                        report.gmsStatus.isPrivileged && report.gmsStatus.isEnabled -> MatrixStatus.VERIFIED
                        report.gmsStatus.isPrivileged -> MatrixStatus.NEEDS_ACTION
                        else -> MatrixStatus.BLOCKED
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                MatrixRow(
                    title = stringResource(R.string.cc_row_gsf_play),
                    detail = "GSF=${report.gsfStatus.isEnabled} · Play=${report.playStoreStatus.isEnabled}",
                    status = if (report.gsfStatus.isEnabled && report.playStoreStatus.isEnabled) MatrixStatus.VERIFIED else MatrixStatus.NEEDS_ACTION,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                MatrixRow(
                    title = stringResource(R.string.cc_row_aa),
                    detail = if (report.androidAutoStatus.versionName != null) {
                        "v${report.androidAutoStatus.versionName} · priv=${report.androidAutoStatus.isPrivileged} · dualClash=${report.hasDualAppsConflict}"
                    } else {
                        "Not installed"
                    },
                    status = when {
                        report.androidAutoStatus.isPrivileged && !report.hasDualAppsConflict -> MatrixStatus.VERIFIED
                        report.androidAutoStatus.versionName != null && report.hasDualAppsConflict -> MatrixStatus.NEEDS_ACTION
                        report.androidAutoStatus.versionName != null -> MatrixStatus.BLOCKED
                        else -> MatrixStatus.NEEDS_ACTION
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                val hyperOk = report.aaRestrictedSettingsAllowed &&
                    report.aaBackgroundAllowed &&
                    report.aaDozeWhitelisted &&
                    report.aaNotificationListenerAllowed
                MatrixRow(
                    title = stringResource(R.string.cc_row_perms),
                    detail = "${report.aaGrantedPermissionsCount}/${report.aaExpectedPermissionsCount} runtime · RS=${yn(report.aaRestrictedSettingsAllowed)} BG=${yn(report.aaBackgroundAllowed)} Doze=${yn(report.aaDozeWhitelisted)} NL=${yn(report.aaNotificationListenerAllowed)} Auto=${yn(report.aaMiuiAutostartAllowed)}",
                    status = if (report.aaGrantedPermissionsCount == report.aaExpectedPermissionsCount && hyperOk) {
                        MatrixStatus.VERIFIED
                    } else {
                        MatrixStatus.NEEDS_ACTION
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                val roleHeld = report.automotiveRoleHoldersRaw.contains("com.google.android.projection.gearhead")
                MatrixRow(
                    title = stringResource(R.string.cc_row_role),
                    detail = "GmsCnOverlay=${report.hasGmsCnOverlay} · holder=${report.automotiveRoleHoldersRaw.ifBlank { "none" }}",
                    status = if (roleHeld) MatrixStatus.VERIFIED else MatrixStatus.BLOCKED,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                val hasGps = report.locationProvidersSummary.contains("gps", ignoreCase = true)
                val hasFused = report.locationProvidersSummary.contains("fused", ignoreCase = true)
                MatrixRow(
                    title = stringResource(R.string.cc_row_gps),
                    detail = "gps=${yn(hasGps)} · fused=${yn(hasFused)}",
                    status = if (hasGps && hasFused) MatrixStatus.VERIFIED else if (hasGps) MatrixStatus.NEEDS_ACTION else MatrixStatus.BLOCKED,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                MatrixRow(
                    title = stringResource(R.string.cc_row_carwith),
                    detail = if (report.carWithInstalled) "com.miui.carlink" else "Not found",
                    status = if (report.carWithInstalled) MatrixStatus.VERIFIED else MatrixStatus.PENDING,
                )
            }
        }
    }
}

@Composable
private fun Error22VerdictCard(
    report: DeepDiagnosticsReport,
    adbConnected: Boolean,
    isBusy: Boolean,
    onOpenCarWith: () -> Unit,
    onShareReport: () -> Unit,
    onRequestRollback: () -> Unit,
) {
    val isCnBlocked = report.feasibilityVerdict == AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED
    val accent = if (isCnBlocked) Amber else Coral
    val bodyRes = if (isCnBlocked) R.string.cc_verdict_cn_body else R.string.cc_verdict_no_gms_body

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.1f)),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = accent)
                Text(stringResource(R.string.cc_verdict_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(bodyRes), style = MaterialTheme.typography.bodySmall)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (report.carWithInstalled) {
                    Button(
                        onClick = onOpenCarWith,
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.cc_btn_open_carwith), maxLines = 1)
                    }
                }
                FilledTonalButton(
                    onClick = onShareReport,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.Share, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.cc_btn_share_report), maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onRequestRollback,
                enabled = adbConnected && !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.cc_btn_rollback))
            }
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
                    text = stringResource(R.string.cc_last_commands_toggle, report.successCount, report.totalCount),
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
                            enabled = state.isAdbConnected && !state.isBusy,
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
    expanded: Boolean,
    onToggle: () -> Unit,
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
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.cc_console_title, logs.size),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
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
private fun MatrixRow(title: String, detail: String, status: MatrixStatus) {
    val tint = when (status) {
        MatrixStatus.VERIFIED -> Emerald
        MatrixStatus.NEEDS_ACTION -> Amber
        MatrixStatus.BLOCKED -> Coral
        MatrixStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusTextRes = when (status) {
        MatrixStatus.VERIFIED -> R.string.cc_status_verified
        MatrixStatus.NEEDS_ACTION -> R.string.cc_status_action
        MatrixStatus.BLOCKED -> R.string.cc_status_blocked
        MatrixStatus.PENDING -> R.string.cc_status_pending
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Surface(color = tint.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
            Text(
                text = stringResource(statusTextRes),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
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
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

private fun openAndroidAutoStore(context: Context) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${XiaomiSetupEngine.ANDROID_AUTO_PKG}"))
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${XiaomiSetupEngine.ANDROID_AUTO_PKG}"))
    if (!runCatching { context.startActivity(market.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) {
        runCatching { context.startActivity(web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private fun openCarWithDirect(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(XiaomiSetupEngine.CARWITH_PKG)
    if (launch != null) {
        runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private fun shareTextReport(context: Context, report: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "XiaomiTool China Verification Report")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, "Share Verification Report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
