package io.github.intelgigabyte.xiaomitool.feature.setup

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DiagnosticsParser
import io.github.intelgigabyte.xiaomitool.core.installer.MicrogReleaseInstaller
import javax.inject.Inject
import javax.inject.Singleton

enum class CommandItemStatus {
    SUCCESS,
    BLOCKED_SECURITY_SETTINGS,
    SYSTEM_RESTRICTED,
    FAILED,
}

data class CommandStepSpec(
    val label: String,
    val command: String,
    val optionalOrSystemLocked: Boolean = false,
)

data class CommandItemResult(
    val label: String,
    val command: String,
    val status: CommandItemStatus,
    val detail: String,
)

data class BatchActionReport(
    val results: List<CommandItemResult>,
    val requiresSecuritySettings: Boolean,
) {
    val successCount: Int get() = results.count { it.status == CommandItemStatus.SUCCESS }
    val restrictedCount: Int get() = results.count { it.status == CommandItemStatus.SYSTEM_RESTRICTED }
    val failedCount: Int
        get() = results.count {
            it.status == CommandItemStatus.FAILED || it.status == CommandItemStatus.BLOCKED_SECURITY_SETTINGS
        }
    val requiredTotalCount: Int get() = results.size - restrictedCount
    val totalCount: Int get() = results.size
}

data class AutoSetupOutcome(
    val actionReport: BatchActionReport,
    val verificationReport: DeepDiagnosticsReport,
    val androidAutoInstalled: Boolean,
)

/**
 * Non-root deep HyperOS China intervention engine translating `Choultion-Rudas/AARoleFix`,
 * `sn-00-x/aa4mg`, and `Chokage/MicroG-Xiaomi` (`app.revanced.android.gms`) into Shizuku / Wireless ADB
 * (`uid=2000`) operations without root.
 */
@Singleton
class XiaomiSetupEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
    private val microgInstaller: MicrogReleaseInstaller,
) {
    /**
     * Step 2: Unblocks HyperOS China FCM (`mtalk.google.com:5228`), `PowerKeeper`/`Greezer`/`Millet`
     * freezing, wakes Core Google Services (`gms`, `gsf`, `vending`), and starts the persistent
     * `uid=2000` Millet/FCM Watchdog (via Shizuku `UserService` OR standalone Wireless ADB `app_process`).
     */
    suspend fun unblockHyperOsFcmAndCorePlay(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val steps = buildHyperOsFcmAndCorePlaySteps()
        val actionReport = runBatch(steps)
        ensureBackgroundMilletWatchdog()

        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()
        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = verificationReport.isAndroidAutoInstalled,
        )
    }

    /**
     * Step 3: Configures permissions, Fused/GNSS location access, battery & Millet exemptions,
     * and FCM/MCS push socket for Xiaomi microG (`app.revanced.android.gms` or `org.microg.gms`).
     */
    suspend fun configureMicrogEnvironment(
        targetPkg: String = MicrogReleaseInstaller.XIAOMI_MICROG_PKG,
    ): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val milletRaw = adbSession.runShell("settings get system MILLET_NO_RESTRICT_APP").getOrNull()?.stdout.orEmpty()
        val mergedMillet = DiagnosticsParser.mergeMilletNoRestrictList(
            milletRaw,
            MILLET_PROTECTED_PACKAGES + targetPkg,
        )

        val steps = mutableListOf(
            CommandStepSpec("Pin Xiaomi microG in MILLET_NO_RESTRICT_APP", "settings put system MILLET_NO_RESTRICT_APP '$mergedMillet'"),
            CommandStepSpec("microG Doze whitelist", "dumpsys deviceidle whitelist +$targetPkg"),
            CommandStepSpec("microG RUN_ANY_IN_BACKGROUND", "cmd appops set $targetPkg RUN_ANY_IN_BACKGROUND allow"),
            CommandStepSpec("microG ACCESS_RESTRICTED_SETTINGS", "appops set $targetPkg ACCESS_RESTRICTED_SETTINGS allow", optionalOrSystemLocked = true),
            CommandStepSpec("microG SYSTEM_ALERT_WINDOW", "appops set $targetPkg SYSTEM_ALERT_WINDOW allow"),
            CommandStepSpec("microG FINE_LOCATION", "pm grant $targetPkg android.permission.ACCESS_FINE_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG COARSE_LOCATION", "pm grant $targetPkg android.permission.ACCESS_COARSE_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG BACKGROUND_LOCATION", "pm grant $targetPkg android.permission.ACCESS_BACKGROUND_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG POST_NOTIFICATIONS", "pm grant $targetPkg android.permission.POST_NOTIFICATIONS", optionalOrSystemLocked = true),
            CommandStepSpec("microG READ_PHONE_STATE", "pm grant $targetPkg android.permission.READ_PHONE_STATE", optionalOrSystemLocked = true),
            CommandStepSpec("microG GET_ACCOUNTS", "pm grant $targetPkg android.permission.GET_ACCOUNTS", optionalOrSystemLocked = true),
            CommandStepSpec("microG BLUETOOTH_CONNECT", "pm grant $targetPkg android.permission.BLUETOOTH_CONNECT", optionalOrSystemLocked = true),
            CommandStepSpec("microG BLUETOOTH_SCAN", "pm grant $targetPkg android.permission.BLUETOOTH_SCAN", optionalOrSystemLocked = true),
            CommandStepSpec("Enable High-Accuracy GNSS Mode", "settings put secure location_mode 3", optionalOrSystemLocked = true),
            CommandStepSpec("Wake microG Push / MCS Socket", "am broadcast -a org.microg.gms.gcm.RECONNECT -p $targetPkg", optionalOrSystemLocked = true),
        )

        val pkgDump = adbSession.runShell("dumpsys package $targetPkg").getOrNull()?.stdout.orEmpty()
        DiagnosticsParser.parsePackageUid(pkgDump)?.let { uid ->
            steps.add(
                CommandStepSpec(
                    "Exempt microG UID $uid from netpolicy",
                    "cmd netpolicy add restrict-background-whitelist $uid",
                    optionalOrSystemLocked = true,
                ),
            )
        }

        val actionReport = runBatch(steps)
        ensureBackgroundMilletWatchdog()
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()
        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = verificationReport.isAndroidAutoInstalled,
        )
    }

    /**
     * Step 4: Non-root translation of `AARoleFix` + `aa4mg` over Shizuku / Wireless ADB (`uid=2000`):
     * 1. Installs & enables bundled `xiaomitool-aa-role-overlay.apk` (`AARoleFix` / `AndroidAutoOverlay` RRO).
     * 2. Installs bundled `xiaomitool-tts-stub.apk` / `xiaomitool-velvet-stub.apk` if the phone is missing
     *    Google Speech Services or Google Search (`aa4mg` dependency stubs).
     * 3. Re-binds sideloaded Android Auto & Google Maps to `installer=com.android.vending` via in-place
     *    `pm install -r -d -i com.android.vending <on_device_apk_paths>` (zero `set-installer` `SecurityException`!).
     * 4. Grants all 15 runtime + 3 development permissions, unlocks `ACCESS_RESTRICTED_SETTINGS`,
     *    enables `NotificationListenerService`, runs `cmd role set-bypassing-role-qualification true` +
     *    `SYSTEM_AUTOMOTIVE_PROJECTION`, disables mutable CN overlays, and associates Car Bluetooth CDM.
     */
    suspend fun injectDeepAndroidAutoProjection(
        carBluetoothMac: String? = null,
        installMissingDependencyStubs: Boolean = true,
        onProgressStatus: (String) -> Unit = {},
    ): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val aaPathOut = adbSession.runShell("pm path $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val aaInstalled = aaPathOut.contains("package:")
        check(aaInstalled) {
            "Android Auto ($ANDROID_AUTO_PKG) is not installed yet. Install it from Google Play or the APK installer first."
        }

        val preResults = mutableListOf<CommandItemResult>()

        // A. Check & install aa4mg dependency stubs ONLY if real Google TTS / Google App are missing
        if (installMissingDependencyStubs) {
            val ttsExists = adbSession.runShell("pm path $GOOGLE_TTS_PKG").getOrNull()?.stdout.orEmpty().contains("package:")
            if (!ttsExists) {
                onProgressStatus("Google Speech Services missing -> installing bundled TTS dependency stub…")
                microgInstaller.installBundledHelperApk(MicrogReleaseInstaller.ASSET_TTS_STUB, onProgressStatus)
                    .onSuccess {
                        preResults.add(
                            CommandItemResult(
                                label = "Install aa4mg Speech Dependency Stub ($GOOGLE_TTS_PKG)",
                                command = "install bundled ${MicrogReleaseInstaller.ASSET_TTS_STUB}",
                                status = CommandItemStatus.SUCCESS,
                                detail = "Installed clean-room stub",
                            ),
                        )
                    }
            }

            val searchExists = adbSession.runShell("pm path $GOOGLE_SEARCH_PKG").getOrNull()?.stdout.orEmpty().contains("package:")
            if (!searchExists) {
                onProgressStatus("Google Search missing -> installing bundled Search dependency stub…")
                microgInstaller.installBundledHelperApk(MicrogReleaseInstaller.ASSET_VELVET_STUB, onProgressStatus)
                    .onSuccess {
                        preResults.add(
                            CommandItemResult(
                                label = "Install aa4mg Search Dependency Stub ($GOOGLE_SEARCH_PKG)",
                                command = "install bundled ${MicrogReleaseInstaller.ASSET_VELVET_STUB}",
                                status = CommandItemStatus.SUCCESS,
                                detail = "Installed clean-room stub",
                            ),
                        )
                    }
            }
        }

        // B. Re-bind Android Auto & Google Maps to installer=com.android.vending via in-place session install
        onProgressStatus("Verifying Google Play installer origin for Android Auto & Maps…")
        preResults.add(rebindPackageToPlayStoreOrigin(ANDROID_AUTO_PKG, "Bind Android Auto installer=com.android.vending"))
        val mapsInstalled = adbSession.runShell("pm path $GOOGLE_MAPS_PKG").getOrNull()?.stdout.orEmpty().contains("package:")
        if (mapsInstalled) {
            preResults.add(rebindPackageToPlayStoreOrigin(GOOGLE_MAPS_PKG, "Bind Google Maps installer=com.android.vending"))
        }

        // C. Enable manifest-disabled USB AOA & Duplex entry components (`FirstActivityImpl`, `CarUsbReceiver*`, etc.)
        // Fixes "No installed apps work with this USB accessory" AND `:5277 -> START_DUPLEX` handoff!
        onProgressStatus("Enabling Android Auto USB AOA & Duplex components (FirstActivityImpl)…")
        preResults.add(enableCriticalAndroidAutoComponents())

        onProgressStatus("Applying permissions, HyperOS Millet/BAL 10021 rules & Car CDM…")
        val steps = mutableListOf<CommandStepSpec>()
        steps.addAll(buildHyperOsFcmAndCorePlaySteps())
        steps.addAll(buildDeepAndroidAutoSteps(carBluetoothMac))

        val batch = runBatch(steps)

        // D. Probe Role Qualification Bypass -> if Mainline blocks `systemOnly="true"`, inject GMS Phenotype
        // `CompanionDeviceManager__integration_enabled=false` + `aa4mg` car overrides via FlagOverrideReceiver!
        onProgressStatus("Configuring Projection Role & GMS Phenotype CDM/USB Overrides…")
        val postResults = configureProjectionRoleAndPhenotypeOverrides()

        ensureBackgroundMilletWatchdog()

        val combinedReport = BatchActionReport(
            results = preResults + batch.results + postResults,
            requiresSecuritySettings = batch.requiresSecuritySettings,
        )
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = combinedReport,
            verificationReport = verificationReport,
            androidAutoInstalled = true,
        )
    }

    /**
     * Non-root equivalent of `aa4mg` / `KingInstaller` for 3rd-party Android Auto apps (VietMap,
     * Fermata, Navitel, Zing MP3, Spotify, Waze, etc.): re-installs their existing on-device APKs
     * in-place with `-r -d -i com.android.vending` so Android Auto's Play-check recognizes them!
     */
    suspend fun unlockCarAppsPlayStoreOrigin(packages: List<String>): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        val results = packages.map { pkg ->
            rebindPackageToPlayStoreOrigin(pkg, "Unlock $pkg for Android Auto (com.android.vending)")
        }
        BatchActionReport(results = results, requiresSecuritySettings = false)
    }

    /**
     * Re-binds an already-installed package to `installerPackageName=com.android.vending` without
     * `pm set-installer` `SecurityException`, by checking `dumpsys package` first and using
     * `pm install -r -d -i com.android.vending <all_on_device_apk_paths>` only when needed.
     */
    private suspend fun rebindPackageToPlayStoreOrigin(pkg: String, label: String): CommandItemResult {
        val dump = adbSession.runShell("dumpsys package $pkg").getOrNull()?.stdout.orEmpty()
        val parsed = DiagnosticsParser.parseGmsDumpsys(dump)
        if (parsed.installerPackageName == "com.android.vending") {
            return CommandItemResult(
                label = label,
                command = "verify installerPackageName ($pkg)",
                status = CommandItemStatus.SUCCESS,
                detail = "Already bound to com.android.vending",
            )
        }

        val pmPathOut = adbSession.runShell("pm path $pkg").getOrNull()?.stdout.orEmpty()
        val apkPaths = DiagnosticsParser.parsePmPaths(pmPathOut)
        if (apkPaths.isEmpty()) {
            return CommandItemResult(
                label = label,
                command = "pm path $pkg",
                status = CommandItemStatus.SYSTEM_RESTRICTED,
                detail = "Package path not found",
            )
        }

        val quotedPaths = apkPaths.joinToString(" ") { "'$it'" }
        val installCmd = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            "pm install -r -d --bypass-low-target-sdk-block -i com.android.vending $quotedPaths"
        } else {
            "pm install -r -d -i com.android.vending $quotedPaths"
        }

        val res = adbSession.runShell(installCmd, timeoutMs = 60_000L).getOrNull()
        val out = res?.stdout?.ifBlank { res.stderr }?.trim().orEmpty()
        val ok = res != null && res.isSuccess && out.contains("Success", ignoreCase = true)
        return CommandItemResult(
            label = label,
            command = "pm install -r -d -i com.android.vending ($pkg)",
            status = if (ok) CommandItemStatus.SUCCESS else CommandItemStatus.SYSTEM_RESTRICTED,
            detail = if (ok) "Bound to com.android.vending" else out.ifBlank { "Skipped" }.take(200),
        )
    }

    private suspend fun ensureBackgroundMilletWatchdog() {
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(true)
        } else {
            // Launch standalone uid=2000 app_process Millet Watchdog daemon over Wireless ADB!
            val appPkg = context.packageName
            val startCmd = "APK_PATH=\$(pm path $appPkg | head -n 1 | cut -d: -f2); " +
                "if [ -n \"\$APK_PATH\" ]; then " +
                "CLASSPATH=\"\$APK_PATH\" nohup app_process /system/bin --nice-name=xt_millet_daemon " +
                "io.github.intelgigabyte.xiaomitool.core.server.XiaomiToolStandaloneDaemon >/dev/null 2>&1 & " +
                "fi"
            adbSession.runShell(startCmd)
        }
    }

    suspend fun cleanDualAppsConflictUser999(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        val steps = listOf(
            CommandStepSpec(
                "Remove User 999 Android Auto clone",
                "pm uninstall --user 999 $ANDROID_AUTO_PKG",
                optionalOrSystemLocked = true,
            ),
            CommandStepSpec(
                "Remove User 999 Google Maps clone",
                "pm uninstall --user 999 $GOOGLE_MAPS_PKG",
                optionalOrSystemLocked = true,
            ),
        )
        runBatch(steps)
    }

    suspend fun resetUsbAndCarHandshakeState(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        val usbFix = enableCriticalAndroidAutoComponents()
        val steps = listOf(
            CommandStepSpec("Force-stop stuck Android Auto session", "am force-stop $ANDROID_AUTO_PKG"),
            CommandStepSpec(
                "Allow HyperOS Background Launch (op 10021)",
                "cmd appops set $ANDROID_AUTO_PKG 10021 allow",
                optionalOrSystemLocked = true,
            ),
            CommandStepSpec(
                "Refresh CompanionDevice associations",
                "cmd companiondevice refresh-cache",
                optionalOrSystemLocked = true,
            ),
            CommandStepSpec(
                "Foreground Android Auto Settings (BAL exemption)",
                "am start -a com.google.android.projection.gearhead.SETTINGS -p $ANDROID_AUTO_PKG",
                optionalOrSystemLocked = true,
            ),
        )
        val batch = runBatch(steps)
        BatchActionReport(
            results = listOf(usbFix) + batch.results,
            requiresSecuritySettings = batch.requiresSecuritySettings,
        )
    }

    /**
     * Enables Android Auto's manifest-disabled USB Open Accessory & Duplex entry components
     * (`FirstActivityImpl`, `CarUsbReceiver`, `CarUsbReceiverTPlus`, `VnLaunchPadActivity`, etc.)
     * which GMS `ComponentInitReceiver` leaves `enabled=false` on Xiaomi China ROMs (`cn.google.services`),
     * causing Android's "No installed apps work with this USB accessory" dialog and `:5277` drops.
     */
    private suspend fun enableCriticalAndroidAutoComponents(): CommandItemResult {
        val aaDump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val gmsDump = adbSession.runShell("dumpsys package com.google.android.gms").getOrNull()?.stdout.orEmpty()

        val candidates = LinkedHashSet<String>()
        candidates.addAll(KNOWN_CRITICAL_AA_COMPONENTS)
        DiagnosticsParser.discoverProjectionComponentsToEnable(aaDump, ANDROID_AUTO_PKG)
            .filterNot { it.contains("Bugreport", ignoreCase = true) }
            .forEach { candidates.add(it) }
        DiagnosticsParser.discoverProjectionComponentsToEnable(gmsDump, "com.google.android.gms")
            .filter { it.contains("FirstActivity", ignoreCase = true) || it.contains("FlagOverrideReceiver", ignoreCase = true) }
            .forEach { candidates.add(it) }

        var enabledCount = 0
        for (comp in candidates) {
            val res = adbSession.runShell("pm enable --user 0 '$comp'").getOrNull()
            if (res != null && res.isSuccess && !res.stdout.contains("Unknown component", ignoreCase = true)) {
                enabledCount++
            }
        }

        val queryOut = adbSession.runShell(
            "cmd package query-activities --brief -a android.hardware.usb.action.USB_ACCESSORY_ATTACHED",
        ).getOrNull()?.stdout.orEmpty()
        val usbActive = DiagnosticsParser.parseUsbAccessoryHandlerActive(queryOut)

        return CommandItemResult(
            label = "Enable Android Auto USB AOA & Duplex Entry (FirstActivityImpl)",
            command = "pm enable --user 0 $ANDROID_AUTO_PKG/...FirstActivityImpl (+$enabledCount components)",
            status = if (usbActive) CommandItemStatus.SUCCESS else CommandItemStatus.SYSTEM_RESTRICTED,
            detail = if (usbActive) {
                "USB_ACCESSORY_ATTACHED active ($enabledCount components enabled)"
            } else {
                queryOut.ifBlank { "FirstActivityImpl not resolved" }.take(180)
            },
        )
    }

    /**
     * Attempts AOSP `uid=2000` Role Qualification Bypass for `SYSTEM_AUTOMOTIVE_PROJECTION`, and
     * injects GMS Phenotype overrides via `com.google.android.gms.phenotype.FLAG_OVERRIDE`:
     * - When Mainline `PermissionController` blocks `SYSTEM_AUTOMOTIVE_PROJECTION` (`systemOnly="true"`),
     *   sets `CompanionDeviceManager__integration_enabled=false` so `gearhead`'s `:car` process skips
     *   the Android 13–17 CDM `SYSTEM_AUTOMOTIVE_PROJECTION` registration crash (`IllegalStateException:
     *   Failed to register vehicle with CDM`), plus sets `AudioPolicy__use_single_channel_capture=true`,
     *   `UsbBabysitterFeature__handle_accessory_model_android=true`, and `aa4mg` app-validation bypasses!
     */
    private suspend fun configureProjectionRoleAndPhenotypeOverrides(): List<CommandItemResult> {
        val out = mutableListOf<CommandItemResult>()

        adbSession.runShell("cmd role set-bypassing-role-qualification true")
        adbSession.runShell(
            "cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION $ANDROID_AUTO_PKG",
        )
        val holdersRaw = adbSession.runShell(
            "cmd role get-role-holders --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION",
        ).getOrNull()?.stdout?.trim().orEmpty()
        val roleHeld = holdersRaw.contains(ANDROID_AUTO_PKG)

        // Enable GMS FlagOverrideReceiver on stock GMS & Xiaomi microG
        val gmsTargets = mutableListOf("com.google.android.gms")
        val microgPath = adbSession.runShell("pm path ${MicrogReleaseInstaller.XIAOMI_MICROG_PKG}").getOrNull()?.stdout.orEmpty()
        if (microgPath.contains("package:")) {
            gmsTargets.add(MicrogReleaseInstaller.XIAOMI_MICROG_PKG)
        }
        gmsTargets.forEach { gmsPkg ->
            adbSession.runShell("pm enable --user 0 '$gmsPkg/com.google.android.gms.phenotype.service.FlagOverrideReceiver'")
        }

        // Discover signed-in Google account emails so Phenotype overrides apply to all user scopes ("*", "", and account)
        val accountsOut = adbSession.runShell("dumpsys account").getOrNull()?.stdout.orEmpty()
        val googleUsers = LinkedHashSet<String>().apply {
            add("*")
            add("")
            Regex("""Account\s*\{\s*name=([^,\s}]+)\s*,\s*type=com\.google\s*}""")
                .findAll(accountsOut)
                .forEach { add(it.groupValues[1].trim()) }
        }

        val cdmFlagVal = if (roleHeld) "true" else "false"
        val gearheadConfigPkgs = listOf(
            ANDROID_AUTO_PKG,
            "$ANDROID_AUTO_PKG#$ANDROID_AUTO_PKG",
        )

        var broadcastOk = false
        for (gmsPkg in gmsTargets) {
            for (userScope in googleUsers) {
                for (cfgPkg in gearheadConfigPkgs) {
                    val ghCmd = "am broadcast -a com.google.android.gms.phenotype.FLAG_OVERRIDE " +
                        "-n $gmsPkg/com.google.android.gms.phenotype.service.FlagOverrideReceiver " +
                        "--es package '$cfgPkg' --es user '$userScope' --ez commit true " +
                        "--esa flags CompanionDeviceManager__integration_enabled,GearheadCarService__use_gearhead_for_projection,AppValidation__should_bypass_validation,AppValidation__play_install_api,UnknownSources__allow_full_screen_apps,AudioPolicy__use_single_channel_capture " +
                        "--esa values $cdmFlagVal,true,true,false,true,true " +
                        "--esa types boolean,boolean,boolean,boolean,boolean,boolean"
                    val res = adbSession.runShell(ghCmd).getOrNull()
                    if (res != null && res.isSuccess && res.stdout.contains("Broadcast completed", ignoreCase = true)) {
                        broadcastOk = true
                    }

                    val emptyBlocklistCmd = "am broadcast -a com.google.android.gms.phenotype.FLAG_OVERRIDE " +
                        "-n $gmsPkg/com.google.android.gms.phenotype.service.FlagOverrideReceiver " +
                        "--es package '$cfgPkg' --es user '$userScope' --ez commit true " +
                        "--esa flags AppValidation__blocked_packages_by_installer " +
                        "--esa values '' " +
                        "--esa types string"
                    adbSession.runShell(emptyBlocklistCmd)
                }

                val carCmd = "am broadcast -a com.google.android.gms.phenotype.FLAG_OVERRIDE " +
                    "-n $gmsPkg/com.google.android.gms.phenotype.service.FlagOverrideReceiver " +
                    "--es package 'com.google.android.gms.car' --es user '$userScope' --ez commit true " +
                    "--esa flags should_bypass_validation,FrameworkCarProjectionValidatorFlags__use_package_manager_api_for_installed_by_play_check,CarConnectionHandoffFeature__bypass_first_activity,CarConnectionHandoffFeature__start_setup_from_first_activity_and_receiver,UsbBabysitterFeature__handle_accessory_model_android,UsbBabysitterFeature__force_launch_first_activity " +
                    "--esa values true,false,false,true,true,true " +
                    "--esa types boolean,boolean,boolean,boolean,boolean,boolean"
                adbSession.runShell(carCmd)
            }
        }

        // Notify gearhead's PhenotypeUpdateBackgroundBroadcastReceiver and recycle :car if 5277 isn't currently active
        adbSession.runShell(
            "am broadcast -a com.google.android.gms.phenotype.UPDATE -p $ANDROID_AUTO_PKG " +
                "--es com.google.android.gms.phenotype.PACKAGE_NAME $ANDROID_AUTO_PKG",
        )
        val tcpOut = adbSession.runShell("cat /proc/net/tcp /proc/net/tcp6 2>/dev/null").getOrNull()?.stdout.orEmpty()
        if (!DiagnosticsParser.parseHeadUnitServerListening(tcpOut)) {
            adbSession.runShell("am force-stop $ANDROID_AUTO_PKG")
        }

        out.add(
            CommandItemResult(
                label = if (roleHeld) {
                    "Grant SYSTEM_AUTOMOTIVE_PROJECTION Role"
                } else {
                    "Inject Non-Root GMS Phenotype CDM & USB Projection Bypass"
                },
                command = "FLAG_OVERRIDE CompanionDeviceManager__integration_enabled=$cdmFlagVal + aa4mg car flags",
                status = if (roleHeld || broadcastOk) CommandItemStatus.SUCCESS else CommandItemStatus.SYSTEM_RESTRICTED,
                detail = if (roleHeld) {
                    "SYSTEM_AUTOMOTIVE_PROJECTION role granted directly"
                } else {
                    "Mainline systemOnly=true -> Applied Phenotype CDM Role Bypass & Single-Channel Audio"
                },
            ),
        )
        return out
    }

    private suspend fun buildHyperOsFcmAndCorePlaySteps(): List<CommandStepSpec> {
        val milletRaw = adbSession.runShell("settings get system MILLET_NO_RESTRICT_APP").getOrNull()?.stdout.orEmpty()
        val mergedMillet = DiagnosticsParser.mergeMilletNoRestrictList(milletRaw, MILLET_PROTECTED_PACKAGES)

        // Note: `cmd package unhide` is intentionally omitted because Android 14–17 PermissionEnforcer
        // throws SecurityException for uid=2000, while `pm enable` + `install-existing --user 0` succeeds cleanly.
        val steps = mutableListOf(
            CommandStepSpec("Enable GMS", "pm enable com.google.android.gms"),
            CommandStepSpec("Install-existing GMS (user 0)", "cmd package install-existing --user 0 com.google.android.gms"),
            CommandStepSpec("Enable GSF", "pm enable com.google.android.gsf", optionalOrSystemLocked = true),
            CommandStepSpec("Install-existing GSF (user 0)", "cmd package install-existing --user 0 com.google.android.gsf", optionalOrSystemLocked = true),
            CommandStepSpec("Enable Google Play Store", "pm enable com.android.vending", optionalOrSystemLocked = true),
            CommandStepSpec("Install-existing Play Store (user 0)", "cmd package install-existing --user 0 com.android.vending", optionalOrSystemLocked = true),
            CommandStepSpec(
                label = "HyperOS MILLET_NO_RESTRICT_APP (GMS + microG + AA + Maps)",
                command = "settings put system MILLET_NO_RESTRICT_APP '$mergedMillet'",
            ),
        )

        // Only poke `dumpsys greezer IM GMS disable` when Greezer actually exposes mGmsLimitEnabled=true!
        // Fixes Screenshot 2 `Transaction failed on small parcel` on HyperOS builds without Greezer GMS limit.
        val greezerProbe = adbSession.runShell("dumpsys greezer", timeoutMs = 5_000L).getOrNull()?.stdout.orEmpty()
        if (DiagnosticsParser.parseGreezerGmsLimitEnabled(greezerProbe) == true) {
            steps.add(
                CommandStepSpec(
                    label = "Disable HyperOS Greezer China GMS Freeze",
                    command = "dumpsys greezer IM GMS disable",
                    optionalOrSystemLocked = true,
                ),
            )
        }

        steps.addAll(
            listOf(
                CommandStepSpec("GMS Doze whitelist", "dumpsys deviceidle whitelist +com.google.android.gms"),
                CommandStepSpec("Play Store Doze whitelist", "dumpsys deviceidle whitelist +com.android.vending", optionalOrSystemLocked = true),
                CommandStepSpec("GMS RUN_ANY_IN_BACKGROUND", "cmd appops set com.google.android.gms RUN_ANY_IN_BACKGROUND allow"),
                CommandStepSpec(
                    label = "GMS MIUI Autostart (op 10008)",
                    command = "cmd appops set com.google.android.gms 10008 allow",
                    optionalOrSystemLocked = true,
                ),
                CommandStepSpec(
                    label = "GMS ACCESS_FINE_LOCATION",
                    command = "pm grant com.google.android.gms android.permission.ACCESS_FINE_LOCATION",
                    optionalOrSystemLocked = true,
                ),
                CommandStepSpec(
                    label = "GMS ACCESS_BACKGROUND_LOCATION",
                    command = "pm grant com.google.android.gms android.permission.ACCESS_BACKGROUND_LOCATION",
                    optionalOrSystemLocked = true,
                ),
                CommandStepSpec(
                    label = "Enable High-Accuracy GNSS Location",
                    command = "settings put secure location_mode 3",
                    optionalOrSystemLocked = true,
                ),
                CommandStepSpec(
                    label = "Reconnect FCM Push Socket (port 5228)",
                    command = "am broadcast -a com.google.android.intent.action.GCM_RECONNECT",
                    optionalOrSystemLocked = true,
                ),
            ),
        )

        val gmsDump = adbSession.runShell("dumpsys package com.google.android.gms").getOrNull()?.stdout.orEmpty()
        DiagnosticsParser.parsePackageUid(gmsDump)?.let { gmsUid ->
            steps.add(
                CommandStepSpec(
                    label = "Whitelist GMS UID ($gmsUid) in netpolicy",
                    command = "cmd netpolicy add restrict-background-whitelist $gmsUid",
                    optionalOrSystemLocked = true,
                ),
            )
        }

        return steps
    }

    private suspend fun buildDeepAndroidAutoSteps(carBluetoothMac: String?): List<CommandStepSpec> {
        val steps = mutableListOf<CommandStepSpec>()

        // 1. Grant all 15 runtime permissions
        DANGEROUS_AA_PERMISSIONS.forEach { perm ->
            val shortName = perm.substringAfterLast('.')
            steps.add(CommandStepSpec("AA Grant $shortName", "pm grant $ANDROID_AUTO_PKG $perm"))
        }

        // 2. Grant development-flagged permissions allowed for uid=2000
        steps.add(CommandStepSpec("AA WRITE_SECURE_SETTINGS", "pm grant $ANDROID_AUTO_PKG android.permission.WRITE_SECURE_SETTINGS"))
        steps.add(CommandStepSpec("AA DUMP", "pm grant $ANDROID_AUTO_PKG android.permission.DUMP"))
        steps.add(CommandStepSpec("AA READ_LOGS", "pm grant $ANDROID_AUTO_PKG android.permission.READ_LOGS"))

        // 3. Special AppOps & Android 13–17 Restricted Settings unlock
        steps.add(
            CommandStepSpec(
                label = "AA ACCESS_RESTRICTED_SETTINGS",
                command = "appops set $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(CommandStepSpec("AA SYSTEM_ALERT_WINDOW", "appops set $ANDROID_AUTO_PKG SYSTEM_ALERT_WINDOW allow"))
        steps.add(CommandStepSpec("AA WRITE_SETTINGS", "appops set $ANDROID_AUTO_PKG WRITE_SETTINGS allow"))
        steps.add(CommandStepSpec("AA GET_USAGE_STATS", "appops set $ANDROID_AUTO_PKG GET_USAGE_STATS allow"))
        steps.add(CommandStepSpec("AA RUN_ANY_IN_BACKGROUND", "cmd appops set $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND allow"))
        steps.add(
            CommandStepSpec(
                label = "AA PROJECT_MEDIA",
                command = "appops set $ANDROID_AUTO_PKG PROJECT_MEDIA allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA ACTIVATE_VPN",
                command = "appops set $ANDROID_AUTO_PKG ACTIVATE_VPN allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA TURN_SCREEN_ON",
                command = "appops set $ANDROID_AUTO_PKG TURN_SCREEN_ON allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA START_FOREGROUND",
                command = "appops set $ANDROID_AUTO_PKG START_FOREGROUND allow",
                optionalOrSystemLocked = true,
            ),
        )

        // 4. Battery whitelist, network policy, DND & HyperOS MIUI Autostart / Lockscreen / Background Start (10008, 10020, 10021)
        steps.add(CommandStepSpec("AA Doze whitelist", "dumpsys deviceidle whitelist +$ANDROID_AUTO_PKG"))
        val aaDump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        DiagnosticsParser.parsePackageUid(aaDump)?.let { aaUid ->
            steps.add(
                CommandStepSpec(
                    label = "Whitelist AA UID ($aaUid) in netpolicy",
                    command = "cmd netpolicy add restrict-background-whitelist $aaUid",
                    optionalOrSystemLocked = true,
                ),
            )
        }
        steps.add(
            CommandStepSpec(
                label = "AA Do Not Disturb",
                command = "cmd notification allow_dnd $ANDROID_AUTO_PKG",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA MIUI Autostart (op 10008)",
                command = "cmd appops set $ANDROID_AUTO_PKG 10008 allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA HyperOS Show on Lockscreen (op 10020)",
                command = "cmd appops set $ANDROID_AUTO_PKG 10020 allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "AA HyperOS Background Start Activity (op 10021)",
                command = "cmd appops set $ANDROID_AUTO_PKG 10021 allow",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "GMS HyperOS Background Start Activity (op 10021)",
                command = "cmd appops set com.google.android.gms 10021 allow",
                optionalOrSystemLocked = true,
            ),
        )

        // Also unlock background start & Doze for Open Headunit / Headunit Reloaded if installed on this phone
        for (huPkg in KNOWN_HEADUNIT_RECEIVER_PACKAGES) {
            val huPath = adbSession.runShell("pm path $huPkg").getOrNull()?.stdout.orEmpty()
            if (huPath.contains("package:")) {
                steps.add(CommandStepSpec("HeadUnit ($huPkg) Doze whitelist", "dumpsys deviceidle whitelist +$huPkg", optionalOrSystemLocked = true))
                steps.add(CommandStepSpec("HeadUnit ($huPkg) Background Start (op 10021)", "cmd appops set $huPkg 10021 allow", optionalOrSystemLocked = true))
                steps.add(CommandStepSpec("HeadUnit ($huPkg) SYSTEM_ALERT_WINDOW", "appops set $huPkg SYSTEM_ALERT_WINDOW allow", optionalOrSystemLocked = true))
            }
        }

        // 5. Dynamic NotificationListener component grant (runtime equivalent of AARoleFix config_defaultListenerAccessPackages)
        val listenerComp = discoverNotificationListener(aaDump, ANDROID_AUTO_PKG)
        if (listenerComp != null) {
            steps.add(CommandStepSpec("AA Notification Listener", "cmd notification allow_listener $listenerComp"))
        }

        // 6. Only enable custom RRO if pre-installed in /product/overlay, and disable any mutable China GMS overlays
        // (Avoids Screenshot 2 `OverlayManagerService` commit failed / Unable to retrieve overlay information!)
        val overlayOut = adbSession.runShell("cmd overlay list").getOrNull()?.stdout.orEmpty()
        if (overlayOut.contains(DiagnosticsParser.CUSTOM_AA_OVERLAY_PKG)) {
            steps.add(
                CommandStepSpec(
                    label = "Enable Pre-mounted Automotive RRO Overlay",
                    command = "cmd overlay enable --user 0 ${DiagnosticsParser.CUSTOM_AA_OVERLAY_PKG}",
                    optionalOrSystemLocked = true,
                ),
            )
        }
        val cnOverlays = DiagnosticsParser.parseCnOverlays(overlayOut)
        cnOverlays.mutableOverlays.forEach { overlayPkg ->
            steps.add(
                CommandStepSpec(
                    label = "Disable CN Overlay $overlayPkg",
                    command = "cmd overlay disable --user 0 $overlayPkg",
                    optionalOrSystemLocked = true,
                ),
            )
        }

        // 7. CompanionDeviceManager Automotive Projection Association (when paired Car Bluetooth MAC is selected)
        val cleanMac = carBluetoothMac?.trim()?.uppercase().orEmpty()
        if (MAC_ADDRESS_REGEX.matches(cleanMac)) {
            steps.add(
                CommandStepSpec(
                    label = "CDM Associate Car ($cleanMac)",
                    command = "cmd companiondevice associate 0 $ANDROID_AUTO_PKG $cleanMac android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION false",
                    optionalOrSystemLocked = true,
                ),
            )
        }

        return steps
    }

    suspend fun launchAndroidAuto(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val actionIntent = adbSession.runShell(
            "am start -a com.google.android.projection.gearhead.SETTINGS -p $ANDROID_AUTO_PKG",
        ).getOrNull()
        if (actionIntent != null && actionIntent.isSuccess && !actionIntent.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened Android Auto settings."
        }

        val knownActivity = adbSession.runShell(
            "am start -n $ANDROID_AUTO_PKG/com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity",
        ).getOrNull()
        if (knownActivity != null && knownActivity.isSuccess && !knownActivity.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened Android Auto settings."
        }

        val dump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val dynamicComp = Regex("""$ANDROID_AUTO_PKG/[A-Za-z0-9._$]*SettingsActivity""").find(dump)?.value
        if (dynamicComp != null) {
            val dynRes = adbSession.runShell("am start -n $dynamicComp").getOrNull()
            if (dynRes != null && dynRes.isSuccess && !dynRes.stdout.contains("Error", ignoreCase = true)) {
                return@runCatching "Opened $dynamicComp."
            }
        }

        val appDetails = adbSession.runShell(
            "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$ANDROID_AUTO_PKG",
        ).getOrThrow()
        if (!appDetails.isSuccess) {
            error(appDetails.stdout.ifBlank { "Could not open Android Auto." })
        }
        "Opened Android Auto system info."
    }

    suspend fun launchMicrogSettings(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        val xiaomiPath = adbSession.runShell("pm path ${MicrogReleaseInstaller.XIAOMI_MICROG_PKG}").getOrNull()?.stdout.orEmpty()
        val userPath = adbSession.runShell("pm path $MICROG_USER_PKG").getOrNull()?.stdout.orEmpty()
        val pkg = when {
            xiaomiPath.contains("package:") -> MicrogReleaseInstaller.XIAOMI_MICROG_PKG
            userPath.contains("package:") -> MICROG_USER_PKG
            else -> error("Xiaomi microG is not installed yet.")
        }

        val res = adbSession.runShell("cmd package resolve-activity --brief $pkg").getOrNull()?.stdout.orEmpty()
        val comp = res.lineSequence().lastOrNull { it.contains("/") }?.trim()
        if (!comp.isNullOrBlank()) {
            val start = adbSession.runShell("am start -n $comp").getOrNull()
            if (start != null && start.isSuccess && !start.stdout.contains("Error", ignoreCase = true)) {
                return@runCatching "Opened Xiaomi microG Settings ($pkg)."
            }
        }
        val settingsAct = adbSession.runShell("am start -n $pkg/org.microg.gms.ui.SettingsActivity").getOrNull()
        if (settingsAct != null && settingsAct.isSuccess && !settingsAct.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened Xiaomi microG Settings ($pkg)."
        }
        error("Could not launch microG Settings ($pkg).")
    }

    suspend fun rollbackChanges(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(false)
        }
        val appPkg = context.packageName
        val stopDaemonCmd = "APK_PATH=\$(pm path $appPkg | head -n 1 | cut -d: -f2); " +
            "if [ -n \"\$APK_PATH\" ]; then " +
            "CLASSPATH=\"\$APK_PATH\" app_process /system/bin " +
            "io.github.intelgigabyte.xiaomitool.core.server.XiaomiToolStandaloneDaemon --stop >/dev/null 2>&1; " +
            "fi"
        val steps = listOf(
            CommandStepSpec("Stop Standalone Millet Daemon", stopDaemonCmd, optionalOrSystemLocked = true),
            CommandStepSpec("Disable Automotive RRO Overlay", "cmd overlay disable --user 0 ${DiagnosticsParser.CUSTOM_AA_OVERLAY_PKG}", optionalOrSystemLocked = true),
            CommandStepSpec("Disable Role Qualification Bypass", "cmd role set-bypassing-role-qualification false", optionalOrSystemLocked = true),
            CommandStepSpec("Remove AA Doze whitelist", "dumpsys deviceidle whitelist -$ANDROID_AUTO_PKG", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA background op", "cmd appops set $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND default", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA restricted settings op", "appops set $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS default", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA alert window op", "appops set $ANDROID_AUTO_PKG SYSTEM_ALERT_WINDOW default", optionalOrSystemLocked = true),
            CommandStepSpec("Remove GMS Doze whitelist", "dumpsys deviceidle whitelist -com.google.android.gms", optionalOrSystemLocked = true),
        )
        runBatch(steps)
    }

    private fun discoverNotificationListener(dumpsysOutput: String, targetPkg: String): String? {
        val match = Regex("""$targetPkg/[A-Za-z0-9._$]*NotificationListener[A-Za-z0-9._$]*""")
            .find(dumpsysOutput)
            ?: Regex("""$targetPkg/[A-Za-z0-9._$]*ListenerService[A-Za-z0-9._$]*""").find(dumpsysOutput)
        return match?.value
    }

    private suspend fun runBatch(steps: List<CommandStepSpec>): BatchActionReport {
        val results = mutableListOf<CommandItemResult>()
        var securityBlockedAny = false

        for (spec in steps) {
            val res = adbSession.runShell(spec.command)
            if (res.isFailure) {
                val fallbackStatus = if (spec.optionalOrSystemLocked) {
                    CommandItemStatus.SYSTEM_RESTRICTED
                } else {
                    CommandItemStatus.FAILED
                }
                results.add(
                    CommandItemResult(
                        label = spec.label,
                        command = spec.command,
                        status = fallbackStatus,
                        detail = res.exceptionOrNull()?.message ?: "Execution skipped",
                    ),
                )
                continue
            }
            val shell = res.getOrThrow()
            val out = shell.stdout.ifBlank { shell.stderr }.trim()
            val isRoleOrPrivOrOptionalBlocked = out.contains("not a valid role", ignoreCase = true) ||
                out.contains("Cannot add role holder", ignoreCase = true) ||
                out.contains("does not qualify", ignoreCase = true) ||
                out.contains("is not a changeable permission", ignoreCase = true) ||
                out.contains("Unknown permission", ignoreCase = true) ||
                out.contains("Unknown operation", ignoreCase = true) ||
                out.contains("Neither user 2000", ignoreCase = true) ||
                out.contains("systemOnly", ignoreCase = true) ||
                out.contains("fixed by system", ignoreCase = true) ||
                out.contains("commit failed", ignoreCase = true) ||
                out.contains("Transaction failed", ignoreCase = true)

            val status = when {
                shell.isXiaomiSecuritySettingsBlocked -> {
                    securityBlockedAny = true
                    CommandItemStatus.BLOCKED_SECURITY_SETTINGS
                }
                shell.isSuccess && !out.contains("Exception", ignoreCase = true) && !out.contains("Error:", ignoreCase = true) && !out.contains("Failure:", ignoreCase = true) && !out.contains("Transaction failed", ignoreCase = true) -> {
                    CommandItemStatus.SUCCESS
                }
                isRoleOrPrivOrOptionalBlocked || spec.optionalOrSystemLocked -> {
                    CommandItemStatus.SYSTEM_RESTRICTED
                }
                else -> CommandItemStatus.FAILED
            }

            results.add(
                CommandItemResult(
                    label = spec.label,
                    command = spec.command,
                    status = status,
                    detail = out.ifBlank { if (status == CommandItemStatus.SUCCESS) "OK" else "exit=${shell.exitCode}" }.take(240),
                ),
            )
        }

        return BatchActionReport(
            results = results,
            requiresSecuritySettings = securityBlockedAny,
        )
    }

    companion object {
        const val ANDROID_AUTO_PKG = "com.google.android.projection.gearhead"
        const val GOOGLE_MAPS_PKG = "com.google.android.apps.maps"
        const val GOOGLE_TTS_PKG = "com.google.android.tts"
        const val GOOGLE_SEARCH_PKG = "com.google.android.googlequicksearchbox"
        const val MICROG_USER_PKG = "org.microg.gms"
        const val CARWITH_PKG = "com.miui.carlink"

        private val MAC_ADDRESS_REGEX = Regex("""^[0-9A-F]{2}(:[0-9A-F]{2}){5}$""")

        val MILLET_PROTECTED_PACKAGES = listOf(
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            ANDROID_AUTO_PKG,
            GOOGLE_MAPS_PKG,
            MicrogReleaseInstaller.XIAOMI_MICROG_PKG,
            MICROG_USER_PKG,
        )

        val KNOWN_CRITICAL_AA_COMPONENTS = listOf(
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl",
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiver",
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiverTPlus",
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.carservice.gmscorecompat.CarBluetoothReceiver",
            "$ANDROID_AUTO_PKG/com.google.android.gearhead.vanagon.VnLaunchPadActivity",
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.wireless.setup.service.impl.WirelessStartupActivity",
            "$ANDROID_AUTO_PKG/com.google.android.apps.auto.wireless.setup.receiver.WirelessStartupReceiver",
            "$ANDROID_AUTO_PKG/com.google.android.projection.gearhead.companion.AndroidAutoActivity",
            "$ANDROID_AUTO_PKG/com.google.android.projection.gearhead.frx.SetupActivity",
            "com.google.android.gms/com.google.android.gms.phenotype.service.FlagOverrideReceiver",
        )

        val KNOWN_HEADUNIT_RECEIVER_PACKAGES = listOf(
            "com.andrerinas.openheadunit",
            "gb.xxy.hr",
            "gb.xxy.trial",
        )

        val DANGEROUS_AA_PERMISSIONS: List<String> = DeepAdbDiagnosticsEngine.EXPECTED_RUNTIME_PERMISSIONS
    }
}
