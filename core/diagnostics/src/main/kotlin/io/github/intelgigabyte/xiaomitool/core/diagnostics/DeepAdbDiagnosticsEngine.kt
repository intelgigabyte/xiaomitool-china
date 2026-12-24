package io.github.intelgigabyte.xiaomitool.core.diagnostics

import android.os.Build
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import javax.inject.Inject
import javax.inject.Singleton

enum class AaFeasibilityVerdict {
    /** Both GMS and Android Auto exist as privileged system packages (Global / Xiaomi.eu / rooted). */
    FULL_PRIVILEGED_READY,

    /**
     * Classic Xiaomi CN ROM state: privileged GMS is present (Strategy A works for Google Play,
     * Maps, Fused Location), but Android Auto is NOT a system priv-app and/or GmsCnConfigOverlay
     * strips SYSTEM_AUTOMOTIVE_PROJECTION — car head units often reject with Error 22 without root.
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
    val hiddenGooglePackages: List<String>,
    val locationProvidersSummary: String,
    val recommendedStrategy: RecommendedStrategy,
    val feasibilityVerdict: AaFeasibilityVerdict,
) {
    fun toShareableReport(): String = buildString {
        appendLine("=== XiaomiTool China Deep Diagnostics Report ===")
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
        appendLine()
        appendLine("--- CN ROM Role & Overlay Check ---")
        appendLine("GmsCnConfigOverlay present : $hasGmsCnOverlay")
        appendLine("SYSTEM_AUTOMOTIVE_PROJECTION role : ${automotiveRoleHoldersRaw.ifBlank { "(empty/unavailable)" }}")
        appendLine("Xiaomi ADB Security Settings : ${xiaomiSecuritySettingsEnabled ?: "unknown"}")
        appendLine("Xiaomi Install via USB       : ${xiaomiInstallViaUsbEnabled ?: "unknown"}")
        appendLine()
        appendLine("--- Strategy & Honest Feasibility ---")
        appendLine("Recommended Strategy : $recommendedStrategy")
        appendLine("AA Feasibility       : $feasibilityVerdict")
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
    suspend fun runFullDiagnostics(): Result<DeepDiagnosticsReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected. Pair and connect in Step 3 first." }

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
        val vendingDump = adbSession.runShell("dumpsys package com.android.vending").getOrNull()?.stdout.orEmpty()
        val aaDump = adbSession.runShell("dumpsys package com.google.android.projection.gearhead").getOrNull()?.stdout.orEmpty()

        val gmsStatus = DiagnosticsParser.parseGmsDumpsys(gmsDump)
        val gsfStatus = DiagnosticsParser.parseGmsDumpsys(gsfDump)
        val playStatus = DiagnosticsParser.parseGmsDumpsys(vendingDump)
        val aaStatus = DiagnosticsParser.parseGmsDumpsys(aaDump)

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
            hiddenGooglePackages = googlePackages,
            locationProvidersSummary = locSummary,
            recommendedStrategy = strategy,
            feasibilityVerdict = verdict,
        )
    }
}
