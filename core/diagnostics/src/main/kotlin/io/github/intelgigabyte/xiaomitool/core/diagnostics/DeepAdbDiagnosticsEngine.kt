package io.github.intelgigabyte.xiaomitool.core.diagnostics

import android.os.Build
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AaFeasibilityVerdict {
    /** Both GMS and Android Auto exist as privileged system packages (Global / Xiaomi.eu / rooted). */
    FULL_PRIVILEGED_READY,

    /**
     * Classic Xiaomi / Redmi CN ROM state: privileged GMS is present (Strategy A works for Google Play,
     * Maps, Fused Location), but Android Auto is NOT a system priv-app and/or GmsCnConfigOverlay
     * strips SYSTEM_AUTOMOTIVE_PROJECTION — car head units reject user-installed AA with Error 22.
     */
    CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED,

    /** Privileged GMS is not found on /system or /product; only experimental microG or ROM change. */
    NO_NATIVE_GMS_FOUND,
}

data class DeepDiagnosticsReport(
    val timestampMs: Long,
    val shellUid: Int,
    val deviceModel: String,
    val hyperOsVersion: String,
    val buildIncremental: String,
    val regionProp: String,
    val modDeviceProp: String,
    val romVariant: RomVariant,
    val gmsStatus: GmsPackageStatus,
    val gsfStatus: GmsPackageStatus,
    val playStoreStatus: GmsPackageStatus,
    val androidAutoStatus: GmsPackageStatus,
    val automotiveRoleHoldersRaw: String,
    val hasGmsCnOverlay: Boolean,
    val xiaomiSecuritySettingsEnabled: Boolean?,
    val xiaomiInstallViaUsbEnabled: Boolean?,
    val aaGrantedPermissionsCount: Int,
    val aaExpectedPermissionsCount: Int,
    val aaMissingPermissions: List<String>,
    val aaRestrictedSettingsAllowed: Boolean,
    val aaBackgroundAllowed: Boolean,
    val aaDozeWhitelisted: Boolean,
    val aaNotificationListenerAllowed: Boolean,
    val aaMiuiAutostartAllowed: Boolean,
    val hasDualAppsConflict: Boolean,
    val carWithInstalled: Boolean,
    val hiddenGooglePackages: List<String>,
    val locationProvidersSummary: String,
    val recommendedStrategy: RecommendedStrategy,
    val feasibilityVerdict: AaFeasibilityVerdict,
) {
    val isNativeGmsActive: Boolean
        get() = gmsStatus.isPrivileged && gmsStatus.isEnabled && playStoreStatus.isEnabled

    val isAndroidAutoInstalled: Boolean
        get() = androidAutoStatus.presence != GmsPresence.ABSENT && androidAutoStatus.versionName != null

    val isAndroidAutoFullyPermitted: Boolean
        get() = isAndroidAutoInstalled &&
            aaGrantedPermissionsCount == aaExpectedPermissionsCount &&
            aaRestrictedSettingsAllowed &&
            aaBackgroundAllowed &&
            aaDozeWhitelisted

    fun toShareableReport(): String = buildString {
        appendLine("=== XiaomiTool China Verification Report (Made by Manh Dung) ===")
        appendLine("Device          : ${Build.MANUFACTURER} $deviceModel (API ${Build.VERSION.SDK_INT})")
        appendLine("OS / ROM        : ${hyperOsVersion.ifBlank { "Android ${Build.VERSION.RELEASE}" }} ($romVariant)")
        appendLine("Incremental     : $buildIncremental")
        appendLine("Region / ModDev : region='$regionProp', mod_device='$modDeviceProp'")
        appendLine("ADB Shell UID   : $shellUid")
        appendLine()
        appendLine("--- Packages ---")
        appendLine("GMS             : ${gmsStatus.presence} | v=${gmsStatus.versionName} | sys=${gmsStatus.isSystem} priv=${gmsStatus.isPrivileged} enabled=${gmsStatus.isEnabled}")
        appendLine("GSF             : ${gsfStatus.presence} | v=${gsfStatus.versionName} | sys=${gsfStatus.isSystem} priv=${gsfStatus.isPrivileged} enabled=${gsfStatus.isEnabled}")
        appendLine("Play Store      : ${playStoreStatus.presence} | v=${playStoreStatus.versionName} | enabled=${playStoreStatus.isEnabled}")
        appendLine("Android Auto    : ${androidAutoStatus.presence} | v=${androidAutoStatus.versionName} | sys=${androidAutoStatus.isSystem} priv=${androidAutoStatus.isPrivileged} enabled=${androidAutoStatus.isEnabled}")
        appendLine("Xiaomi CarWith  : ${if (carWithInstalled) "installed (com.miui.carlink)" else "not installed"}")
        appendLine("Dual Apps Clash : $hasDualAppsConflict")
        appendLine()
        appendLine("--- Live OS Verification (Android Auto) ---")
        appendLine("Runtime Perms   : $aaGrantedPermissionsCount / $aaExpectedPermissionsCount verified granted=true")
        if (aaMissingPermissions.isNotEmpty()) {
            appendLine("Missing Perms   : ${aaMissingPermissions.joinToString { it.substringAfterLast('.') }}")
        }
        appendLine("Restricted Ops  : $aaRestrictedSettingsAllowed")
        appendLine("Background Run  : $aaBackgroundAllowed")
        appendLine("Doze Whitelist  : $aaDozeWhitelisted")
        appendLine("Notif Listener  : $aaNotificationListenerAllowed")
        appendLine("MIUI Autostart  : $aaMiuiAutostartAllowed")
        appendLine()
        appendLine("--- CN ROM Role & Overlay Check ---")
        appendLine("GmsCnConfigOverlay present       : $hasGmsCnOverlay")
        appendLine("SYSTEM_AUTOMOTIVE_PROJECTION role: ${automotiveRoleHoldersRaw.ifBlank { "(empty/unavailable)" }}")
        appendLine("Xiaomi ADB Security Settings     : ${xiaomiSecuritySettingsEnabled ?: "unknown"}")
        appendLine("Xiaomi Install via USB           : ${xiaomiInstallViaUsbEnabled ?: "unknown"}")
        appendLine()
        appendLine("--- Error 22 Feasibility Verdict ---")
        appendLine("Recommended Strategy : $recommendedStrategy")
        appendLine("AA Feasibility       : $feasibilityVerdict")
        if (feasibilityVerdict == AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED) {
            appendLine("Root Cause (Error 22): gearhead is NOT in /product/priv-app, roles.xml sets systemOnly=true, and system_server blocks 11 signature|privileged permissions.")
        }
        appendLine()
        appendLine("--- Hidden/System Google Packages (pm list packages -s -u) ---")
        if (hiddenGooglePackages.isEmpty()) {
            appendLine("(none found)")
        } else {
            hiddenGooglePackages.forEach { appendLine("  - $it") }
        }
        appendLine()
        appendLine("--- Location Providers ---")
        appendLine(locationProvidersSummary.ifBlank { "(unavailable)" })
    }
}

@Singleton
class DeepAdbDiagnosticsEngine @Inject constructor(
    private val adbSession: AdbSessionRepository,
) {
    private val _latestReport = MutableStateFlow<DeepDiagnosticsReport?>(null)
    val latestReport: StateFlow<DeepDiagnosticsReport?> = _latestReport.asStateFlow()

    suspend fun runFullDiagnostics(): Result<DeepDiagnosticsReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val idOut = adbSession.runShell("id").getOrThrow().stdout
        val uid = Regex("""uid=(\d+)""").find(idOut)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1

        val hyperOsProp = adbSession.runShell("getprop ro.mi.os.version.name").getOrNull()?.stdout?.trim().orEmpty()
        val miuiProp = adbSession.runShell("getprop ro.miui.ui.version.name").getOrNull()?.stdout?.trim().orEmpty()
        val regionProp = adbSession.runShell("getprop ro.miui.region").getOrNull()?.stdout?.trim().orEmpty()
        val modDevProp = adbSession.runShell("getprop ro.product.mod_device").getOrNull()?.stdout?.trim().orEmpty()
        val incProp = adbSession.runShell("getprop ro.build.version.incremental").getOrNull()?.stdout?.trim().orEmpty()
        val secAdbInput = adbSession.runShell("getprop persist.security.adbinput").getOrNull()?.stdout?.trim().orEmpty()
        val secAdbInstall = adbSession.runShell("getprop persist.security.adbinstall").getOrNull()?.stdout?.trim().orEmpty()

        val sysPackagesRaw = adbSession.runShell("pm list packages -s -u").getOrNull()?.stdout.orEmpty()
        val googlePackages = sysPackagesRaw.lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter {
                it.contains("google", ignoreCase = true) ||
                    it.contains("gearhead", ignoreCase = true) ||
                    it.contains("vending", ignoreCase = true) ||
                    it.contains("microg", ignoreCase = true)
            }
            .sorted()
            .toList()

        val gmsDump = adbSession.runShell("dumpsys package com.google.android.gms").getOrNull()?.stdout.orEmpty()
        val gsfDump = adbSession.runShell("dumpsys package com.google.android.gsf").getOrNull()?.stdout.orEmpty()
        val vendingDump = adbSession.runShell("dumpsys package com.android.vending").getOrNull()?.stdout?.trim().orEmpty()
        val aaDump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()

        val gmsStatus = DiagnosticsParser.parseGmsDumpsys(gmsDump)
        val gsfStatus = DiagnosticsParser.parseGmsDumpsys(gsfDump)
        val playStatus = DiagnosticsParser.parseGmsDumpsys(vendingDump)
        val aaStatus = DiagnosticsParser.parseGmsDumpsys(aaDump)
        val aaInstalled = aaStatus.presence != GmsPresence.ABSENT && aaStatus.versionName != null

        // Post-execution OS-level verification checks for Android Auto (only probe appops if AA is installed)
        val (grantedCount, missingPerms) = if (aaInstalled) {
            DiagnosticsParser.parseGrantedPermissions(
                dumpsysPackageOutput = aaDump,
                expectedPermissions = EXPECTED_RUNTIME_PERMISSIONS,
            )
        } else {
            0 to EXPECTED_RUNTIME_PERMISSIONS
        }
        val restrictedOut = if (aaInstalled) {
            adbSession.runShell("appops get $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val bgOut = if (aaInstalled) {
            adbSession.runShell("appops get $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val autostartOut = if (aaInstalled) {
            adbSession.runShell("appops get $ANDROID_AUTO_PKG 10008").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val dozeOut = adbSession.runShell("dumpsys deviceidle whitelist").getOrNull()?.stdout.orEmpty()
        val notifListenerOut = adbSession.runShell("settings get secure enabled_notification_listeners")
            .getOrNull()?.stdout.orEmpty()

        val usersOut = adbSession.runShell("pm list users").getOrNull()?.stdout.orEmpty()
        val dualPkgsOut = if (usersOut.contains("UserInfo{999:") || usersOut.contains("XSpace", ignoreCase = true)) {
            adbSession.runShell("pm list packages --user 999").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val dualAppsConflict = DiagnosticsParser.parseDualAppsConflict(usersOut, dualPkgsOut)

        val carWithPath = adbSession.runShell("pm path com.miui.carlink").getOrNull()?.stdout.orEmpty()
        val carWithInstalled = carWithPath.contains("package:")

        val roleRes = adbSession.runShell(
            "cmd role get-role-holders --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION",
        ).getOrNull()
        val roleRaw = roleRes?.stdout?.trim().orEmpty()

        val overlayOut = adbSession.runShell("cmd overlay list").getOrNull()?.stdout.orEmpty()
        val hasGmsCnOverlay = overlayOut.contains("GmsCnConfigOverlay", ignoreCase = true) ||
            overlayOut.contains("GmsCn", ignoreCase = true)

        val locOut = adbSession.runShell("dumpsys location").getOrNull()?.stdout.orEmpty()
        val locSummary = locOut.lineSequence()
            .filter { line ->
                line.contains("Location Providers", ignoreCase = true) ||
                    line.contains("gps provider", ignoreCase = true) ||
                    line.contains("fused provider", ignoreCase = true) ||
                    line.contains("network provider", ignoreCase = true) ||
                    line.trimStart().startsWith("gps:") ||
                    line.trimStart().startsWith("fused:")
            }
            .take(12)
            .joinToString("\n")

        val romVariant = DiagnosticsParser.detectRomVariant(regionProp, modDevProp, incProp)
        val strategy = DiagnosticsParser.recommendStrategy(gmsStatus)

        val verdict = when {
            gmsStatus.isPrivileged && aaStatus.isPrivileged -> AaFeasibilityVerdict.FULL_PRIVILEGED_READY
            gmsStatus.isPrivileged -> AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_BUT_AA_PRIVAPP_BLOCKED
            else -> AaFeasibilityVerdict.NO_NATIVE_GMS_FOUND
        }

        val osLabel = when {
            hyperOsProp.isNotBlank() -> "HyperOS $hyperOsProp"
            miuiProp.isNotBlank() -> "MIUI $miuiProp"
            else -> "Android ${Build.VERSION.RELEASE}"
        }

        DeepDiagnosticsReport(
            timestampMs = System.currentTimeMillis(),
            shellUid = uid,
            deviceModel = Build.MODEL,
            hyperOsVersion = osLabel,
            buildIncremental = incProp.ifBlank { Build.VERSION.INCREMENTAL },
            regionProp = regionProp,
            modDeviceProp = modDevProp,
            romVariant = romVariant,
            gmsStatus = gmsStatus,
            gsfStatus = gsfStatus,
            playStoreStatus = playStatus,
            androidAutoStatus = aaStatus,
            automotiveRoleHoldersRaw = roleRaw,
            hasGmsCnOverlay = hasGmsCnOverlay,
            xiaomiSecuritySettingsEnabled = secAdbInput.toIntOrNull()?.let { it == 1 },
            xiaomiInstallViaUsbEnabled = secAdbInstall.toIntOrNull()?.let { it == 1 },
            aaGrantedPermissionsCount = grantedCount,
            aaExpectedPermissionsCount = EXPECTED_RUNTIME_PERMISSIONS.size,
            aaMissingPermissions = missingPerms,
            aaRestrictedSettingsAllowed = DiagnosticsParser.parseAppOpAllowed(restrictedOut),
            aaBackgroundAllowed = DiagnosticsParser.parseAppOpAllowed(bgOut),
            aaDozeWhitelisted = dozeOut.contains(ANDROID_AUTO_PKG),
            aaNotificationListenerAllowed = notifListenerOut.contains(ANDROID_AUTO_PKG),
            aaMiuiAutostartAllowed = DiagnosticsParser.parseAppOpAllowed(autostartOut),
            hasDualAppsConflict = dualAppsConflict,
            carWithInstalled = carWithInstalled,
            hiddenGooglePackages = googlePackages,
            locationProvidersSummary = locSummary,
            recommendedStrategy = strategy,
            feasibilityVerdict = verdict,
        ).also { report ->
            _latestReport.value = report
        }
    }

    companion object {
        const val ANDROID_AUTO_PKG = "com.google.android.projection.gearhead"

        val EXPECTED_RUNTIME_PERMISSIONS = listOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.RECORD_AUDIO",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.READ_CONTACTS",
            "android.permission.READ_CALENDAR",
            "android.permission.SEND_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.BLUETOOTH_SCAN",
            "android.permission.NEARBY_WIFI_DEVICES",
            "android.permission.POST_NOTIFICATIONS",
        )
    }
}
