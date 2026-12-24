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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Troubleshoot
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

private val Emerald = Color(0xFF10B981)
private val Amber = Color(0xFFF59E0B)
private val Coral = Color(0xFFEF4444)

@Composable
fun SetupWizardScreen(
    modifier: Modifier = Modifier,
    viewModel: SetupWizardViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Auto-refresh Developer Options / Wireless Debugging / Wi-Fi when returning from Android Settings!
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

    var showRollbackDialog by remember { mutableStateOf(false) }
    var consoleExpanded by rememberSaveable { mutableStateOf(false) }

    val animatedProgress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = tween(durationMillis = 360),
        label = "setup_progress",
    )

    if (showRollbackDialog) {
        AlertDialog(
            onDismissRequest = { showRollbackDialog = false },
            title = { Text(stringResource(R.string.setup_verify_rollback_confirm_title)) },
            text = { Text(stringResource(R.string.setup_verify_rollback_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRollbackDialog = false
                        viewModel.rollbackChanges()
                    },
                ) {
                    Text(stringResource(R.string.setup_verify_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRollbackDialog = false }) {
                    Text(stringResource(R.string.setup_verify_cancel))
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
        HeroBannerCard(
            readiness = state.localReadiness,
            adbState = state.adbState,
            progress = animatedProgress,
            progressPercent = state.progressPercent,
            stepIndex = state.stepIndex + 1,
            totalSteps = state.totalSteps,
        )

        // Busy indicator banner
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

        // Success / error feedback banners
        state.feedbackMessage?.let { msg ->
            StatusBanner(text = msg, isError = false)
        }
        state.errorMessage?.let { err ->
            StatusBanner(text = err, isError = true)
        }

        AnimatedContent(
            targetState = state.currentStep,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "step_content",
        ) { step ->
            ActiveStepCard(
                step = step,
                state = state,
                onStartPairingNotification = {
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
                onOpenAboutPhone = { launchSettingsAction(context, Settings.ACTION_DEVICE_INFO_SETTINGS) },
                onOpenDevOptions = { launchSettingsAction(context, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) },
                onOpenGoogleServices = { openXiaomiGoogleServicesSettings(context) },
                onOpenAutostart = { openXiaomiAutostartSettings(context) },
                onPickApks = { apkPickerLauncher.launch(arrayOf("*/*")) },
                onBrowseUrl = { url -> openExternalBrowser(context, url) },
                onShareReport = {
                    val report = state.deepReport?.toShareableReport()
                        ?: buildFallbackReport(state)
                    shareTextReport(context, report)
                },
                onRequestRollback = { showRollbackDialog = true },
                viewModel = viewModel,
            )
        }

        // Live ADB Console Drawer
        AdbConsoleCard(
            logs = state.commandLogs,
            expanded = consoleExpanded,
            onToggle = { consoleExpanded = !consoleExpanded },
            onClear = viewModel::clearLogs,
        )

        // Interactive 8-step Roadmap
        RoadmapTimelineCard(
            currentStep = state.currentStep,
            onSelectStep = viewModel::selectStep,
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun HeroBannerCard(
    readiness: LocalReadiness,
    adbState: AdbConnectionState,
    progress: Float,
    progressPercent: Int,
    stepIndex: Int,
    totalSteps: Int,
) {
    val gradient = Brush.linearGradient(
        colors = listOf(Color(0xFFFF6900), Color(0xFFFF8533), Color(0xFFD94600)),
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(gradient)
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = Color.White.copy(alpha = 0.22f), shape = RoundedCornerShape(50)) {
                    Text(
                        text = stringResource(R.string.setup_hero_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }

                val adbLabel = when (adbState) {
                    is AdbConnectionState.Connected -> stringResource(R.string.setup_adb_connected, adbState.shellUid)
                    is AdbConnectionState.PairingFound -> stringResource(R.string.setup_adb_pairing_found, adbState.port)
                    AdbConnectionState.PairingListening -> stringResource(R.string.setup_adb_listening)
                    AdbConnectionState.Connecting -> stringResource(R.string.setup_adb_connecting)
                    is AdbConnectionState.Error -> stringResource(R.string.setup_adb_error)
                    AdbConnectionState.Disconnected -> stringResource(R.string.setup_adb_disconnected)
                }
                val adbBg = when (adbState) {
                    is AdbConnectionState.Connected -> Emerald
                    is AdbConnectionState.Error -> Coral
                    else -> Color.Black.copy(alpha = 0.24f)
                }

                Surface(color = adbBg, shape = RoundedCornerShape(50)) {
                    Text(
                        text = adbLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.setup_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                )
                Text(
                    text = "${readiness.manufacturer} ${readiness.model} · ${readiness.osVersionLabel} (${readiness.romVariant})",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.95f),
                )
                Text(
                    text = stringResource(R.string.setup_hero_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.setup_step_counter, stepIndex, totalSteps),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.92f),
                    )
                    Text(
                        text = stringResource(R.string.setup_progress_percent, progressPercent),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(50)),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun ActiveStepCard(
    step: SetupStep,
    state: SetupWizardUiState,
    onStartPairingNotification: () -> Unit,
    onOpenAboutPhone: () -> Unit,
    onOpenDevOptions: () -> Unit,
    onOpenGoogleServices: () -> Unit,
    onOpenAutostart: () -> Unit,
    onPickApks: () -> Unit,
    onBrowseUrl: (String) -> Unit,
    onShareReport: () -> Unit,
    onRequestRollback: () -> Unit,
    viewModel: SetupWizardViewModel,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = stepIcon(step),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.setup_step_counter, step.ordinal + 1, state.totalSteps),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(step.titleRes),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }

            Text(
                text = stringResource(step.descriptionRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Real functional body per step
            when (step) {
                SetupStep.WELCOME_DEVICE_CHECK -> Step1DeviceCheckBody(
                    readiness = state.localReadiness,
                    onRefresh = viewModel::refreshLocalReadiness,
                    onOpenAboutPhone = onOpenAboutPhone,
                )
                SetupStep.GUIDED_MANUAL_STEPS -> Step2ManualTogglesBody(
                    readiness = state.localReadiness,
                    onRefresh = viewModel::refreshLocalReadiness,
                    onOpenDevOptions = onOpenDevOptions,
                    onOpenGoogleServices = onOpenGoogleServices,
                    onOpenAutostart = onOpenAutostart,
                )
                SetupStep.WIRELESS_ADB_PAIRING -> Step3PairingBody(
                    adbState = state.adbState,
                    isBusy = state.isBusy,
                    onStartPairingNotification = onStartPairingNotification,
                    onAutoConnect = viewModel::autoConnectAdb,
                    onPairManual = viewModel::pairManually,
                    onConnectManual = viewModel::connectManually,
                    onDisconnect = viewModel::disconnectAdb,
                )
                SetupStep.DIAGNOSTICS -> Step4DiagnosticsBody(
                    adbConnected = state.adbState is AdbConnectionState.Connected,
                    isBusy = state.isBusy,
                    report = state.deepReport,
                    onRunDiagnostics = viewModel::runDeepDiagnostics,
                )
                SetupStep.ENABLE_GMS -> Step5EnableGmsBody(
                    adbConnected = state.adbState is AdbConnectionState.Connected,
                    isBusy = state.isBusy,
                    report = state.gmsEnableReport,
                    onEnableGms = viewModel::enableNativeGms,
                    onOpenGoogleServices = onOpenGoogleServices,
                )
                SetupStep.INSTALL_PACKAGES -> Step6InstallApksBody(
                    adbConnected = state.adbState is AdbConnectionState.Connected,
                    isBusy = state.isBusy,
                    stagedApks = state.stagedApks,
                    onPickApks = onPickApks,
                    onDownloadUrl = viewModel::downloadAndStageApk,
                    onInstallViaAdb = viewModel::installStagedApks,
                    onBrowseUrl = onBrowseUrl,
                )
                SetupStep.GRANT_PERMISSIONS -> Step7PermissionsBody(
                    adbConnected = state.adbState is AdbConnectionState.Connected,
                    isBusy = state.isBusy,
                    report = state.permissionsReport,
                    onApplyPermissions = viewModel::applyPermissionsMatrix,
                    onOpenDevOptions = onOpenDevOptions,
                )
                SetupStep.FINAL_VERIFICATION -> Step8VerifyBody(
                    adbConnected = state.adbState is AdbConnectionState.Connected,
                    isBusy = state.isBusy,
                    onLaunchAa = viewModel::launchAndroidAuto,
                    onRunDiagnostics = viewModel::runDeepDiagnostics,
                    onShareReport = onShareReport,
                    onRequestRollback = onRequestRollback,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // Wizard Prev / Next navigation row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.canGoBack) {
                    OutlinedButton(
                        onClick = viewModel::previousStep,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.setup_action_back))
                    }
                }
                if (state.isLastStep) {
                    Button(
                        onClick = viewModel::restart,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.setup_action_restart))
                    }
                } else {
                    Button(
                        onClick = viewModel::nextStep,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text(stringResource(R.string.setup_action_next))
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Step1DeviceCheckBody(
    readiness: LocalReadiness,
    onRefresh: () -> Unit,
    onOpenAboutPhone: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CheckRow(
            label = "${readiness.manufacturer} ${readiness.model} · API ${readiness.apiLevel}",
            ok = readiness.apiLevel >= 30,
        )
        CheckRow(
            label = "${readiness.osVersionLabel} (${readiness.romVariant})",
            ok = true,
        )
        CheckRow(
            label = stringResource(R.string.setup_check_wifi),
            ok = readiness.wifiConnected,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onRefresh,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.setup_action_refresh))
            }
            FilledTonalButton(
                onClick = onOpenAboutPhone,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.setup_action_open_device_info), maxLines = 1)
            }
        }
    }
}

@Composable
private fun Step2ManualTogglesBody(
    readiness: LocalReadiness,
    onRefresh: () -> Unit,
    onOpenDevOptions: () -> Unit,
    onOpenGoogleServices: () -> Unit,
    onOpenAutostart: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CheckRow(stringResource(R.string.setup_check_dev_options), readiness.devOptionsEnabled)
        CheckRow(stringResource(R.string.setup_check_usb_debug), readiness.usbDebuggingEnabled)
        CheckRow(stringResource(R.string.setup_check_wifi_debug), readiness.wirelessDebuggingEnabled)
        CheckRow(stringResource(R.string.setup_check_wifi), readiness.wifiConnected)

        Surface(
            color = Amber.copy(alpha = 0.12f),
            shape = RoundedCornerShape(14.dp),
        ) {
            Text(
                text = stringResource(R.string.setup_manual_xiaomi_note),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(12.dp),
            )
        }

        FilledTonalButton(
            onClick = onOpenDevOptions,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_action_open_dev_options))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onOpenGoogleServices,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.setup_action_open_google_services), maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenAutostart,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.setup_action_open_autostart), maxLines = 1)
            }
        }

        OutlinedButton(
            onClick = onRefresh,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.setup_action_refresh))
        }
    }
}

@Composable
private fun Step3PairingBody(
    adbState: AdbConnectionState,
    isBusy: Boolean,
    onStartPairingNotification: () -> Unit,
    onAutoConnect: () -> Unit,
    onPairManual: (String, String, String) -> Unit,
    onConnectManual: (String, String) -> Unit,
    onDisconnect: () -> Unit,
) {
    var host by rememberSaveable { mutableStateOf("127.0.0.1") }
    var port by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onStartPairingNotification,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_pair_start_notification))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(
                onClick = onAutoConnect,
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Link, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.setup_pair_auto_connect), maxLines = 1)
            }
            if (adbState is AdbConnectionState.Connected) {
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = !isBusy,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.LinkOff, null, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Manual Split-Screen fallback inputs
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.setup_pair_manual_header),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text(stringResource(R.string.setup_pair_host_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(1.3f),
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter { c -> c.isDigit() } },
                        label = { Text(stringResource(R.string.setup_pair_port_label)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text(stringResource(R.string.setup_pair_code_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { onPairManual(host, port, code) },
                        enabled = !isBusy && port.isNotBlank() && code.length == 6,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.setup_pair_btn_pair))
                    }
                    OutlinedButton(
                        onClick = { onConnectManual(host, port) },
                        enabled = !isBusy && port.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(stringResource(R.string.setup_pair_btn_connect))
                    }
                }
            }
        }
    }
}

@Composable
private fun Step4DiagnosticsBody(
    adbConnected: Boolean,
    isBusy: Boolean,
    report: io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport?,
    onRunDiagnostics: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!adbConnected) {
            Surface(color = Amber.copy(alpha = 0.14f), shape = RoundedCornerShape(14.dp)) {
                Text(
                    text = stringResource(R.string.setup_diag_need_adb),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Button(
            onClick = onRunDiagnostics,
            enabled = adbConnected && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.Troubleshoot, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_diag_run_btn))
        }

        if (report != null) {
            val verdictText = when (report.feasibilityVerdict) {
                AaFeasibilityVerdict.FULL_PRIVILEGED_READY -> stringResource(R.string.setup_diag_verdict_full)
                AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED -> stringResource(R.string.setup_diag_verdict_cn_blocked)
                AaFeasibilityVerdict.NO_NATIVE_GMS_FOUND -> stringResource(R.string.setup_diag_verdict_no_gms)
            }
            val verdictColor = when (report.feasibilityVerdict) {
                AaFeasibilityVerdict.FULL_PRIVILEGED_READY -> Emerald
                AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED -> Amber
                AaFeasibilityVerdict.NO_NATIVE_GMS_FOUND -> Coral
            }

            Surface(
                color = verdictColor.copy(alpha = 0.14f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, verdictColor.copy(alpha = 0.4f)),
            ) {
                Text(
                    text = verdictText,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(14.dp),
                )
            }

            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Text(
                    text = report.toShareableReport(),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                )
            }
        }
    }
}

@Composable
private fun Step5EnableGmsBody(
    adbConnected: Boolean,
    isBusy: Boolean,
    report: BatchActionReport?,
    onEnableGms: () -> Unit,
    onOpenGoogleServices: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.setup_gms_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onEnableGms,
            enabled = adbConnected && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_gms_enable_btn))
        }
        FilledTonalButton(
            onClick = onOpenGoogleServices,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_action_open_google_services))
        }
        if (report != null) {
            BatchResultList(report)
        }
    }
}

@Composable
private fun Step6InstallApksBody(
    adbConnected: Boolean,
    isBusy: Boolean,
    stagedApks: List<io.github.intelgigabyte.xiaomitool.core.installer.StagedApkInfo>,
    onPickApks: () -> Unit,
    onDownloadUrl: (String, String) -> Unit,
    onInstallViaAdb: () -> Unit,
    onBrowseUrl: (String) -> Unit,
) {
    var downloadUrl by rememberSaveable { mutableStateOf("") }
    var expectedSha by rememberSaveable { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalButton(
            onClick = onPickApks,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_install_pick_files))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { onBrowseUrl("https://www.apkmirror.com/apk/google-inc/android-auto/") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.setup_install_open_apkmirror_aa), maxLines = 1)
            }
            OutlinedButton(
                onClick = { onBrowseUrl("https://www.apkmirror.com/apk/google-inc/google-play-services/") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(stringResource(R.string.setup_install_open_apkmirror_gms), maxLines = 1)
            }
        }

        // Direct URL download option
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = downloadUrl,
                    onValueChange = { downloadUrl = it },
                    label = { Text(stringResource(R.string.setup_install_url_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = { expectedSha = it },
                    label = { Text(stringResource(R.string.setup_install_sha_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { onDownloadUrl(downloadUrl, expectedSha) },
                    enabled = !isBusy && downloadUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Rounded.CloudDownload, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.setup_install_download_btn))
                }
            }
        }

        if (stagedApks.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stagedApks.forEach { apk ->
                        Column {
                            Text(
                                text = "${apk.displayName} (${apk.sizeBytes / 1024} KB)",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            apk.packageName?.let { pkg ->
                                Text(
                                    text = "$pkg · v${apk.versionName ?: "?"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = if (apk.isKnownGoogleSigner) {
                                    stringResource(R.string.setup_install_google_verified)
                                } else {
                                    stringResource(R.string.setup_install_custom_signer)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (apk.isKnownGoogleSigner) Emerald else Amber,
                            )
                            Text(
                                text = "SHA-256: ${apk.fileSha256.take(24)}…",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onInstallViaAdb,
                enabled = adbConnected && !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 13.dp),
            ) {
                Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.setup_install_run_adb))
            }
        }
    }
}

@Composable
private fun Step7PermissionsBody(
    adbConnected: Boolean,
    isBusy: Boolean,
    report: BatchActionReport?,
    onApplyPermissions: () -> Unit,
    onOpenDevOptions: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.setup_perm_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onApplyPermissions,
            enabled = adbConnected && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_perm_apply_btn))
        }
        if (report?.requiresSecuritySettings == true) {
            FilledTonalButton(
                onClick = onOpenDevOptions,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.setup_action_open_dev_options))
            }
        }
        if (report != null) {
            BatchResultList(report)
        }
    }
}

@Composable
private fun Step8VerifyBody(
    adbConnected: Boolean,
    isBusy: Boolean,
    onLaunchAa: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onShareReport: () -> Unit,
    onRequestRollback: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onLaunchAa,
            enabled = adbConnected && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.DirectionsCar, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_verify_launch_aa))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(
                onClick = onRunDiagnostics,
                enabled = adbConnected && !isBusy,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Troubleshoot, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.setup_action_refresh))
            }
            FilledTonalButton(
                onClick = onShareReport,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.setup_verify_share_report), maxLines = 1)
            }
        }

        OutlinedButton(
            onClick = onRequestRollback,
            enabled = adbConnected && !isBusy,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.Rounded.Restore, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.setup_verify_rollback))
        }
    }
}

@Composable
private fun BatchResultList(report: BatchActionReport) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            report.results.forEach { item ->
                val color = when (item.status) {
                    CommandItemStatus.SUCCESS -> Emerald
                    CommandItemStatus.SYSTEM_RESTRICTED -> Amber
                    CommandItemStatus.BLOCKED_SECURITY_SETTINGS,
                    CommandItemStatus.FAILED,
                    -> Coral
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(color),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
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

@Composable
private fun AdbConsoleCard(
    logs: List<AdbCommandLog>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onClear: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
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
                    text = stringResource(R.string.setup_console_title, logs.size),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (logs.isNotEmpty() && expanded) {
                    TextButton(onClick = onClear) {
                        Text(stringResource(R.string.setup_console_clear))
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                )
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
                            text = stringResource(R.string.setup_console_empty),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = Color(0xFF9CA3AF),
                        )
                    } else {
                        logs.takeLast(20).reversed().forEach { log ->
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
private fun CheckRow(label: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Surface(
            color = if (ok) Emerald.copy(alpha = 0.14f) else Amber.copy(alpha = 0.14f),
            shape = RoundedCornerShape(50),
        ) {
            Text(
                text = stringResource(if (ok) R.string.setup_check_on else R.string.setup_check_off),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (ok) Emerald else Amber,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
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

@Composable
private fun RoadmapTimelineCard(
    currentStep: SetupStep,
    onSelectStep: (SetupStep) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(vertical = 14.dp)) {
            Text(
                text = stringResource(R.string.setup_roadmap_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
            SetupStep.entries.forEachIndexed { index, step ->
                val isCompleted = index < currentStep.ordinal
                val isCurrent = index == currentStep.ordinal
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectStep(step) }
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            else Color.Transparent,
                        )
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isCompleted -> Emerald
                                    isCurrent -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isCompleted) {
                            Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
                        } else {
                            Text(
                                text = "${index + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isCurrent) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = stringResource(step.titleRes),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(
                            when {
                                isCompleted -> R.string.setup_status_done
                                isCurrent -> R.string.setup_status_active
                                else -> R.string.setup_status_upcoming
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isCompleted -> Emerald
                            isCurrent -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

private fun stepIcon(step: SetupStep): ImageVector = when (step) {
    SetupStep.WELCOME_DEVICE_CHECK -> Icons.Rounded.Smartphone
    SetupStep.GUIDED_MANUAL_STEPS -> Icons.Rounded.Tune
    SetupStep.WIRELESS_ADB_PAIRING -> Icons.Rounded.Wifi
    SetupStep.DIAGNOSTICS -> Icons.Rounded.Troubleshoot
    SetupStep.ENABLE_GMS -> Icons.Rounded.CloudDownload
    SetupStep.INSTALL_PACKAGES -> Icons.Rounded.InstallMobile
    SetupStep.GRANT_PERMISSIONS -> Icons.Rounded.VerifiedUser
    SetupStep.FINAL_VERIFICATION -> Icons.Rounded.DirectionsCar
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
    val wirelessOk = runCatching {
        context.startActivity(
            Intent("android.settings.WIFI_DEBUGGING_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
    if (!wirelessOk) {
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

private fun openExternalBrowser(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun shareTextReport(context: Context, report: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "XiaomiTool China Diagnostics Report")
        putExtra(Intent.EXTRA_TEXT, report)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, "Share Diagnostics Report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun buildFallbackReport(state: SetupWizardUiState): String = buildString {
    appendLine("=== XiaomiTool China Local Report ===")
    appendLine("Device: ${state.localReadiness.manufacturer} ${state.localReadiness.model}")
    appendLine("OS: ${state.localReadiness.osVersionLabel} (${state.localReadiness.romVariant})")
    appendLine("Android: ${state.localReadiness.androidRelease} (API ${state.localReadiness.apiLevel})")
    appendLine("ADB State: ${state.adbState}")
    appendLine("Recent ADB Logs:")
    state.commandLogs.takeLast(20).forEach {
        appendLine("  $ ${it.command} -> exit=${it.exitCode} | ${it.outputPreview.take(120)}")
    }
}
