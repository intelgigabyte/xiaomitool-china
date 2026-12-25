package io.github.intelgigabyte.xiaomitool.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Wifi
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.intelgigabyte.xiaomitool.R
import io.github.intelgigabyte.xiaomitool.core.adb.AdbConnectionState
import io.github.intelgigabyte.xiaomitool.data.LocalDeviceSnapshot
import io.github.intelgigabyte.xiaomitool.data.LocalPackageProbe
import io.github.intelgigabyte.xiaomitool.ui.theme.StatusAmber
import io.github.intelgigabyte.xiaomitool.ui.theme.StatusEmerald

@Composable
fun DiagnosticsScreen(
    snapshot: LocalDeviceSnapshot?,
    adbState: AdbConnectionState,
    deepDiagnostics: DeepDiagnosticsState,
    lastExportPath: String?,
    lastExportError: String?,
    onRefresh: () -> Unit,
    onRunDeepDiagnostics: () -> Unit,
    onExportLog: () -> Unit,
    buildShareReport: () -> String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.diagnostics_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = stringResource(R.string.diagnostics_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = onRefresh) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.diagnostics_action_refresh),
                )
            }
        }

        if (snapshot != null) {
            // 2x2 Bento Telemetry Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoMetricTile(
                    icon = Icons.Rounded.Smartphone,
                    label = stringResource(R.string.diagnostics_label_model),
                    value = "${snapshot.manufacturer} ${snapshot.model}\n${snapshot.osVersionLabel} (${snapshot.romVariant})",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                BentoMetricTile(
                    icon = Icons.Rounded.Android,
                    label = stringResource(R.string.diagnostics_label_android),
                    value = "Android ${snapshot.androidRelease}\nAPI ${snapshot.apiLevel}",
                    tint = StatusEmerald,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoMetricTile(
                    icon = Icons.Rounded.Wifi,
                    label = stringResource(R.string.diagnostics_label_wifi),
                    value = stringResource(
                        if (snapshot.isWifiConnected) {
                            R.string.diagnostics_status_ready
                        } else {
                            R.string.diagnostics_status_off
                        },
                    ),
                    tint = if (snapshot.isWifiConnected) StatusEmerald else StatusAmber,
                    modifier = Modifier.weight(1f),
                )
                BentoMetricTile(
                    icon = Icons.Rounded.GpsFixed,
                    label = stringResource(R.string.diagnostics_label_gps),
                    value = if (snapshot.locationProviders.isNotEmpty()) {
                        snapshot.locationProviders.joinToString(", ")
                    } else {
                        stringResource(
                            if (snapshot.isGpsEnabled) R.string.diagnostics_status_ready else R.string.diagnostics_status_off,
                        )
                    },
                    tint = if (snapshot.isGpsEnabled) StatusEmerald else StatusAmber,
                    modifier = Modifier.weight(1f),
                )
            }

            // Live Google / AA Package Probe Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = stringResource(R.string.diagnostics_packages_section),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    val probes = listOf(
                        stringResource(R.string.diagnostics_pkg_gms) to snapshot.gmsProbe,
                        stringResource(R.string.diagnostics_pkg_gsf) to snapshot.gsfProbe,
                        stringResource(R.string.diagnostics_pkg_playstore) to snapshot.playStoreProbe,
                        stringResource(R.string.diagnostics_pkg_microg) to snapshot.xiaomiMicrogProbe,
                        stringResource(R.string.diagnostics_pkg_aa) to snapshot.androidAutoProbe,
                    )

                    probes.forEachIndexed { idx, (label, probe) ->
                        PackageProbeRow(label = label, probe = probe)
                        if (idx < probes.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
            }

            // Deep ADB Diagnostics Card (LIVE EXECUTABLE!)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.diagnostics_adb_section),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = if (adbState is AdbConnectionState.Connected) {
                                    "Connected (uid=${adbState.shellUid})"
                                } else {
                                    stringResource(R.string.diagnostics_adb_pending)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Button(
                        onClick = onRunDeepDiagnostics,
                        enabled = adbState is AdbConnectionState.Connected && !deepDiagnostics.running,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        if (deepDiagnostics.running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.diagnostics_run_deep_adb))
                    }

                    deepDiagnostics.error?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    deepDiagnostics.report?.let { rep ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(
                                text = rep.toShareableReport(),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                            )
                        }
                    }
                }
            }

            // System & Build Details Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.diagnostics_device_section),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    DetailLine(
                        icon = Icons.Rounded.Security,
                        label = stringResource(R.string.diagnostics_label_patch),
                        value = snapshot.securityPatch,
                    )
                    DetailLine(
                        icon = Icons.Rounded.Memory,
                        label = stringResource(R.string.diagnostics_label_abi),
                        value = snapshot.primaryAbi,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.diagnostics_label_build),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = snapshot.fingerprint,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                            )
                        }
                    }
                }
            }
        }

        // Real Share + Copy + Save Log buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    val report = buildShareReport()
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "XiaomiTool China Diagnostics")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(intent, context.getString(R.string.diagnostics_share_report)),
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(vertical = 14.dp),
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.diagnostics_share_report), maxLines = 1)
            }

            FilledTonalButton(
                onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("XiaomiTool Diagnostics", buildShareReport()))
                    copiedNotice = true
                },
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, null, modifier = Modifier.size(18.dp))
            }
        }

        OutlinedButton(
            onClick = onExportLog,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(vertical = 13.dp),
        ) {
            Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.diagnostics_export_logs))
        }

        if (copiedNotice) {
            Surface(color = StatusEmerald.copy(alpha = 0.12f), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = StatusEmerald, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.diagnostics_copied), style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (lastExportPath != null) {
            Surface(color = StatusEmerald.copy(alpha = 0.12f), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, tint = StatusEmerald, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.diagnostics_export_success, lastExportPath),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        if (lastExportError != null) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.diagnostics_export_error, lastExportError),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun BentoMetricTile(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PackageProbeRow(label: String, probe: LocalPackageProbe) {
    val badgeBg = when {
        probe.installed && probe.enabled -> StatusEmerald.copy(alpha = 0.14f)
        probe.installed -> StatusAmber.copy(alpha = 0.14f)
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val badgeFg = when {
        probe.installed && probe.enabled -> StatusEmerald
        probe.installed -> StatusAmber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = when {
        probe.installed && probe.enabled && probe.isSystemApp -> stringResource(R.string.diagnostics_pkg_state_sys_enabled)
        probe.installed && probe.enabled -> stringResource(R.string.diagnostics_pkg_state_enabled)
        probe.installed -> stringResource(R.string.diagnostics_pkg_state_disabled)
        else -> stringResource(R.string.diagnostics_pkg_state_missing)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = probe.versionName ?: probe.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(color = badgeBg, shape = RoundedCornerShape(50)) {
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = badgeFg,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun DetailLine(icon: ImageVector, label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
