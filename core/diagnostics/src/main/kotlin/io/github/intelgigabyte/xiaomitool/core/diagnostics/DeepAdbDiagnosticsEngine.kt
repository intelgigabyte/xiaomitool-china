package io.github.intelgigabyte.xiaomitool.core.diagnostics

import android.os.Build
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AaFeasibilityVerdict {
    FULL_PRIVILEGED_READY,
    CN_ROM_NATIVE_GMS_DEEP_INTERVENTION,
    NO_NATIVE_GMS_MICROG_READY,
}

data class DeepDiagnosticsReport(
    val timestampMs: Long,
    val privilegeBackend: PrivilegeBackend,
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
    val microgStatus: GmsPackageStatus,
    val activeMicrogPackage: String?,
    val isGmsMicrogFlavor: Boolean,
    val androidAutoStatus: GmsPackageStatus,
    val aaRoleOverlayInstalled: Boolean = false,
    val speechServicesInstalled: Boolean,
    val googleSearchInstalled: Boolean,
    val cnRestrictionFeatures: List<String>,
    val milletExemptPackages: Set<String>,
    val greezerGmsLimitEnabled: Boolean?,
    val fcmStatus: FcmProbeStatus,
    val automotiveRoleHoldersRaw: String,
    val companionAssociationsRaw: String,
    val cnOverlays: CnOverlayInspectResult,
    val hasGmsCnOverlay: Boolean,
    val bondedBluetoothDevices: List<PairedBluetoothDevice>,
    val sideloadedCarAppsToRebind: List<String>,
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
    val aaMiuiBackgroundStartAllowed: Boolean = false,
    val aaUsbAccessoryHandlerActive: Boolean = false,
    val aaHeadUnitServerListening: Boolean = false,
    val hasDualAppsConflict: Boolean,
    val carWithInstalled: Boolean,
    val hiddenGooglePackages: List<String>,
    val locationProvidersSummary: String,
    val recommendedStrategy: RecommendedStrategy,
    val feasibilityVerdict: AaFeasibilityVerdict,
) {
    /**
     * True once GMS (or microG) is active AND exempted from Xiaomi's Millet/Greezer freezer.
     * Fixes Screenshot 1 false "ĐANG BỊ CHẶN" when Millet=OK, GreezerLim=off, and FCM 5228=CONNECTED!
     */
    val isNativeGmsActive: Boolean
        get() = gmsStatus.isEnabled || isMicrogInstalled || fcmStatus.connected

    val isMicrogInstalled: Boolean
        get() = (microgStatus.presence != GmsPresence.ABSENT && microgStatus.versionName != null) || isGmsMicrogFlavor

    val isHyperOsFcmUnblocked: Boolean
        get() = (
            milletExemptPackages.contains("com.google.android.gms") ||
                milletExemptPackages.contains(DeepAdbDiagnosticsEngine.MICROG_XIAOMI_PKG) ||
                milletExemptPackages.contains(DeepAdbDiagnosticsEngine.MICROG_USER_PKG)
            ) && (greezerGmsLimitEnabled != true)

    val isAndroidAutoInstalled: Boolean
        get() = androidAutoStatus.presence != GmsPresence.ABSENT && androidAutoStatus.versionName != null

    val isAaInstallerPlayStore: Boolean
        get() = androidAutoStatus.installerPackageName == "com.android.vending"

    val areAaDependenciesSatisfied: Boolean
        get() = speechServicesInstalled && googleSearchInstalled

    val isAutomotiveRoleHeld: Boolean
        get() = automotiveRoleHoldersRaw.contains(DeepAdbDiagnosticsEngine.ANDROID_AUTO_PKG)

    val isAndroidAutoFullyPermitted: Boolean
        get() = isAndroidAutoInstalled &&
            aaUsbAccessoryHandlerActive &&
            aaGrantedPermissionsCount == aaExpectedPermissionsCount &&
            aaBackgroundAllowed &&
            aaDozeWhitelisted &&
            milletExemptPackages.contains(DeepAdbDiagnosticsEngine.ANDROID_AUTO_PKG)

    fun toShareableReport(): String = buildString {
        appendLine("=== XiaomiTool China Deep System Report (Made by Manh Dung) ===")
        appendLine("Device          : ${Build.MANUFACTURER} $deviceModel (API ${Build.VERSION.SDK_INT})")
        appendLine("OS / ROM        : ${hyperOsVersion.ifBlank { "Android ${Build.VERSION.RELEASE}" }} ($romVariant)")
        appendLine("Incremental     : $buildIncremental")
        appendLine("Backend / UID   : $privilegeBackend (uid=$shellUid)")
        appendLine()
        appendLine("--- HyperOS China FCM & Core Play Freeze State ---")
        appendLine("CN Restrictions : ${cnRestrictionFeatures.joinToString().ifBlank { "none" }}")
        appendLine("Millet Exempt   : GMS=${milletExemptPackages.contains("com.google.android.gms")} | AA=${milletExemptPackages.contains(DeepAdbDiagnosticsEngine.ANDROID_AUTO_PKG)} | microG=${milletExemptPackages.contains(DeepAdbDiagnosticsEngine.MICROG_XIAOMI_PKG) || milletExemptPackages.contains(DeepAdbDiagnosticsEngine.MICROG_USER_PKG)}")
        appendLine("Greezer GMS Lim : ${greezerGmsLimitEnabled ?: "off"}")
        appendLine("FCM Socket      : connected=${fcmStatus.connected} (${fcmStatus.endpointSummary})")
        appendLine()
        appendLine("--- GMS / microG / Android Auto & aa4mg Dependencies ---")
        appendLine("GMS             : ${gmsStatus.presence} | v=${gmsStatus.versionName} | sys=${gmsStatus.isSystem} | priv=${gmsStatus.isPrivileged} | active=${gmsStatus.isEnabled}")
        appendLine("GSF             : ${gsfStatus.presence} | v=${gsfStatus.versionName} | active=${gsfStatus.isEnabled}")
        appendLine("Play Store      : ${playStoreStatus.presence} | v=${playStoreStatus.versionName} | active=${playStoreStatus.isEnabled}")
        appendLine("Xiaomi microG   : pkg=${activeMicrogPackage ?: "none"} | v=${microgStatus.versionName} | active=${microgStatus.isEnabled}")
        appendLine("Android Auto    : ${androidAutoStatus.presence} | v=${androidAutoStatus.versionName} | installer=${androidAutoStatus.installerPackageName ?: "sideload"} | active=${androidAutoStatus.isEnabled}")
        appendLine("Speech (TTS)    : $speechServicesInstalled (com.google.android.tts)")
        appendLine("Google Search   : $googleSearchInstalled (com.google.android.googlequicksearchbox)")
        appendLine("Dual Apps Clash : $hasDualAppsConflict")
        appendLine()
        appendLine("--- Android Auto Projection, Overlays & Permissions ---")
        appendLine("Runtime Perms   : $aaGrantedPermissionsCount / $aaExpectedPermissionsCount granted")
        if (aaMissingPermissions.isNotEmpty()) {
            appendLine("Missing Perms   : ${aaMissingPermissions.joinToString { it.substringAfterLast('.') }}")
        }
        appendLine("Restricted Ops  : $aaRestrictedSettingsAllowed | Background=$aaBackgroundAllowed | Doze=$aaDozeWhitelisted | Notif=$aaNotificationListenerAllowed")
        appendLine("USB AOA Handler : active=$aaUsbAccessoryHandlerActive (FirstActivityImpl) | MIUI BG Start(10021)=$aaMiuiBackgroundStartAllowed | HeadUnit 5277=$aaHeadUnitServerListening")
        appendLine("Projection Role : ${automotiveRoleHoldersRaw.ifBlank { "(none)" }}")
        appendLine("CDM Associations: ${companionAssociationsRaw.lineSequence().take(4).joinToString(" ; ").ifBlank { "(none)" }}")
        appendLine("AA Role Overlay : active=${cnOverlays.customAutomotiveOverlayActive} | CN mutable=${cnOverlays.mutableOverlays} | CN static=${cnOverlays.staticOverlays}")
        appendLine("Security Toggle : adbinput=${xiaomiSecuritySettingsEnabled ?: "unknown"} | adbinstall=${xiaomiInstallViaUsbEnabled ?: "unknown"}")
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
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val backend = adbSession.activeBackend
        val idOut = adbSession.runShell("id").getOrThrow().stdout
        val uid = Regex("""uid=(\d+)""").find(idOut)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1

        val hyperOsProp = adbSession.runShell("getprop ro.mi.os.version.name").getOrNull()?.stdout?.trim().orEmpty()
        val miuiProp = adbSession.runShell("getprop ro.miui.ui.version.name").getOrNull()?.stdout?.trim().orEmpty()
        val regionProp = adbSession.runShell("getprop ro.miui.region").getOrNull()?.stdout?.trim().orEmpty()
        val modDevProp = adbSession.runShell("getprop ro.product.mod_device").getOrNull()?.stdout?.trim().orEmpty()
        val incProp = adbSession.runShell("getprop ro.build.version.incremental").getOrNull()?.stdout?.trim().orEmpty()
        val secAdbInput = adbSession.runShell("getprop persist.security.adbinput").getOrNull()?.stdout?.trim().orEmpty()
        val secAdbInstall = adbSession.runShell("getprop persist.security.adbinstall").getOrNull()?.stdout?.trim().orEmpty()

        val featuresRaw = adbSession.runShell("pm list features").getOrNull()?.stdout.orEmpty()
        val cnFeatures = DiagnosticsParser.parseCnGoogleRestrictionFeatures(featuresRaw)

        val milletRaw = adbSession.runShell("settings get system MILLET_NO_RESTRICT_APP").getOrNull()?.stdout.orEmpty()
        val milletSet = DiagnosticsParser.parseMilletNoRestrictList(milletRaw)

        val greezerRaw = adbSession.runShell("dumpsys greezer").getOrNull()?.stdout.orEmpty()
        val greezerGmsLim = DiagnosticsParser.parseGreezerGmsLimitEnabled(greezerRaw)

        val sysPackagesRaw = adbSession.runShell("pm list packages -s -u").getOrNull()?.stdout.orEmpty()
        val googlePackages = sysPackagesRaw.lineSequence()
            .map { it.removePrefix("package:").trim() }
            .filter {
                it.contains("google", ignoreCase = true) ||
                    it.contains("gearhead", ignoreCase = true) ||
                    it.contains("vending", ignoreCase = true) ||
                    it.contains("microg", ignoreCase = true) ||
                    it.contains("revanced", ignoreCase = true)
            }
            .sorted()
            .toList()

        val gmsDump = adbSession.runShell("dumpsys package com.google.android.gms").getOrNull()?.stdout.orEmpty()
        val gsfDump = adbSession.runShell("dumpsys package com.google.android.gsf").getOrNull()?.stdout.orEmpty()
        val vendingDump = adbSession.runShell("dumpsys package com.android.vending").getOrNull()?.stdout?.trim().orEmpty()

        // Probe both Xiaomi-compatible microG (`app.revanced.android.gms` from MicroG-Xiaomi / ReVanced GmsCore)
        // and upstream `org.microg.gms`
        val xiaomiMicrogDump = adbSession.runShell("dumpsys package $MICROG_XIAOMI_PKG").getOrNull()?.stdout.orEmpty()
        val xiaomiMicrogStatus = DiagnosticsParser.parseGmsDumpsys(xiaomiMicrogDump)
        val upstreamMicrogDump = adbSession.runShell("dumpsys package $MICROG_USER_PKG").getOrNull()?.stdout.orEmpty()
        val upstreamMicrogStatus = DiagnosticsParser.parseGmsDumpsys(upstreamMicrogDump)

        val (microgStatus, activeMicrogPkg) = when {
            xiaomiMicrogStatus.presence != GmsPresence.ABSENT && xiaomiMicrogStatus.versionName != null ->
                xiaomiMicrogStatus to MICROG_XIAOMI_PKG
            upstreamMicrogStatus.presence != GmsPresence.ABSENT && upstreamMicrogStatus.versionName != null ->
                upstreamMicrogStatus to MICROG_USER_PKG
            else -> GmsPackageStatus(presence = GmsPresence.ABSENT) to null
        }

        val aaDump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()

        val gmsStatus = DiagnosticsParser.parseGmsDumpsys(gmsDump)
        val gsfStatus = DiagnosticsParser.parseGmsDumpsys(gsfDump)
        val playStatus = DiagnosticsParser.parseGmsDumpsys(vendingDump)
        val isGmsMicrogFlavor = gmsDump.contains("org.microg.gms", ignoreCase = true)
        val aaStatus = DiagnosticsParser.parseGmsDumpsys(aaDump)
        val aaInstalled = aaStatus.presence != GmsPresence.ABSENT && aaStatus.versionName != null

        // Check aa4mg required dependency packages (Google TTS + Google Search)
        val ttsPath = adbSession.runShell("pm path $GOOGLE_TTS_PKG").getOrNull()?.stdout.orEmpty()
        val velvetPath = adbSession.runShell("pm path $GOOGLE_SEARCH_PKG").getOrNull()?.stdout.orEmpty()
        val ttsInstalled = ttsPath.contains("package:")
        val velvetInstalled = velvetPath.contains("package:")

        // Check popular Vietnamese & global car media/nav apps whose installer != com.android.vending
        val installerListRaw = adbSession.runShell("pm list packages -i -3").getOrNull()?.stdout.orEmpty()
        val sideloadedCarApps = installerListRaw.lineSequence()
            .filter { line ->
                KNOWN_CAR_MEDIA_NAV_PACKAGES.any { candidate -> line.contains("package:$candidate ") } &&
                    !line.contains("installer=com.android.vending")
            }
            .map { line -> line.substringAfter("package:").substringBefore(" ").trim() }
            .filter { it != ANDROID_AUTO_PKG && it.isNotBlank() }
            .distinct()
            .toList()

        // Probe FCM socket (Google GMS GcmService or Xiaomi microG McsService)
        val gcmDump = adbSession.runShell(
            "dumpsys activity service com.google.android.gms/.gcm.GcmService",
        ).getOrNull()?.stdout.orEmpty()
        val microgMcsDump = if (activeMicrogPkg != null) {
            adbSession.runShell("dumpsys activity service $activeMicrogPkg/org.microg.gms.gcm.McsService").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val fcmProbe = DiagnosticsParser.parseFcmStatus(
            if (gcmDump.contains(":5228") || gcmDump.contains("Connected to", ignoreCase = true)) {
                gcmDump
            } else if (microgMcsDump.isNotBlank() && !microgMcsDump.contains("(nothing)")) {
                microgMcsDump
            } else {
                gcmDump
            },
        )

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
        val bgStartOut = if (aaInstalled) {
            adbSession.runShell("appops get $ANDROID_AUTO_PKG 10021").getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val usbQueryOut = if (aaInstalled) {
            adbSession.runShell(
                "cmd package query-activities --brief -a android.hardware.usb.action.USB_ACCESSORY_ATTACHED",
            ).getOrNull()?.stdout.orEmpty()
        } else {
            ""
        }
        val tcp5277Out = if (aaInstalled) {
            adbSession.runShell("cat /proc/net/tcp /proc/net/tcp6 2>/dev/null").getOrNull()?.stdout.orEmpty()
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

        val roleRaw = adbSession.runShell(
            "cmd role get-role-holders --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION",
        ).getOrNull()?.stdout?.trim().orEmpty()

        val companionRaw = adbSession.runShell("cmd companiondevice list 0").getOrNull()?.stdout?.trim().orEmpty()

        val overlayOut = adbSession.runShell("cmd overlay list").getOrNull()?.stdout.orEmpty()
        val cnOverlays = DiagnosticsParser.parseCnOverlays(overlayOut)

        val btDump = adbSession.runShell("dumpsys bluetooth_manager").getOrNull()?.stdout.orEmpty()
        val bondedBt = DiagnosticsParser.parseBondedBluetoothDevices(btDump)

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

        val roleHeld = roleRaw.contains(ANDROID_AUTO_PKG)
        val verdict = when {
            aaStatus.isPrivileged || roleHeld -> AaFeasibilityVerdict.FULL_PRIVILEGED_READY
            gmsStatus.isEnabled || gmsStatus.isPrivileged -> AaFeasibilityVerdict.CN_ROM_NATIVE_GMS_DEEP_INTERVENTION
            else -> AaFeasibilityVerdict.NO_NATIVE_GMS_MICROG_READY
        }

        val osLabel = when {
            hyperOsProp.isNotBlank() -> "HyperOS $hyperOsProp"
            miuiProp.isNotBlank() -> "MIUI $miuiProp"
            else -> "Android ${Build.VERSION.RELEASE}"
        }

        DeepDiagnosticsReport(
            timestampMs = System.currentTimeMillis(),
            privilegeBackend = backend,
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
            microgStatus = microgStatus,
            activeMicrogPackage = activeMicrogPkg,
            isGmsMicrogFlavor = isGmsMicrogFlavor,
            androidAutoStatus = aaStatus,
            aaRoleOverlayInstalled = overlayOut.contains(AA_ROLE_OVERLAY_PKG),
            speechServicesInstalled = ttsInstalled,
            googleSearchInstalled = velvetInstalled,
            cnRestrictionFeatures = cnFeatures,
            milletExemptPackages = milletSet,
            greezerGmsLimitEnabled = greezerGmsLim,
            fcmStatus = fcmProbe,
            automotiveRoleHoldersRaw = roleRaw,
            companionAssociationsRaw = companionRaw,
            cnOverlays = cnOverlays,
            hasGmsCnOverlay = cnOverlays.hasAnyCnOverlay,
            bondedBluetoothDevices = bondedBt,
            sideloadedCarAppsToRebind = sideloadedCarApps,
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
            aaMiuiBackgroundStartAllowed = DiagnosticsParser.parseAppOpAllowed(bgStartOut),
            aaUsbAccessoryHandlerActive = DiagnosticsParser.parseUsbAccessoryHandlerActive(usbQueryOut),
            aaHeadUnitServerListening = DiagnosticsParser.parseHeadUnitServerListening(tcp5277Out),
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
        const val AA_ROLE_OVERLAY_PKG = "com.manhdung.xiaomitool.overlay.automotive"
        const val MICROG_XIAOMI_PKG = "app.revanced.android.gms"
        const val MICROG_USER_PKG = "org.microg.gms"
        const val GOOGLE_TTS_PKG = "com.google.android.tts"
        const val GOOGLE_SEARCH_PKG = "com.google.android.googlequicksearchbox"

        val KNOWN_CAR_MEDIA_NAV_PACKAGES = listOf(
            "vn.vietmap.live",
            "com.vietmap.s2",
            "com.navitel",
            "com.waze",
            "com.here.app.maps",
            "org.organicmaps",
            "net.osmand",
            "net.osmand.plus",
            "me.aap.fermata.auto",
            "com.zing.mp3",
            "ht.nct",
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
            "org.videolan.vlc",
            "com.maxmpz.audioplayer",
            "in.krosbits.musicolet",
        )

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
