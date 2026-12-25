package io.github.intelgigabyte.xiaomitool.feature.setup

import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.adb.PrivilegeBackend
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DiagnosticsParser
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
 * Non-root deep HyperOS China intervention engine executing over Shizuku (`uid=2000` UserService)
 * or Built-in Wireless ADB (`uid=2000`):
 *
 * 1. **HyperOS China FCM & Core Play Unblocker**:
 *    - Unfreezes `com.google.android.gms`, `gsf`, `vending`, `org.microg.gms`, `gearhead`, and `maps`
 *      via Xiaomi's hidden `MILLET_NO_RESTRICT_APP` system setting + `dumpsys greezer IM GMS disable`
 *      + `cmd netpolicy add restrict-background-whitelist <uid>` + Shizuku daemon watchdog + FCM reconnect.
 * 2. **microG Environment Configurator**:
 *    - Grants runtime/location/background/overlay permissions & Millet exemptions to official microG packages.
 * 3. **Deep Non-Root Android Auto System Injection**:
 *    - Runs `cmd role set-bypassing-role-qualification true` (`BYPASS_ROLE_QUALIFICATION` held by `com.android.shell`)
 *      followed by `cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION ...`,
 *      disables mutable CN restriction overlays (`cmd overlay disable`), associates paired car Bluetooth
 *      via `cmd companiondevice associate`, sets Play Store installer origin, grants all 15+3 permissions,
 *      and unlocks Android 13–17 Restricted Settings.
 */
@Singleton
class XiaomiSetupEngine @Inject constructor(
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
) {
    /**
     * Unblocks HyperOS China FCM (`mtalk.google.com:5228`), `PowerKeeper`/`Greezer`/`Millet` cgroup freezing,
     * and wakes Core Google Services (`gms`, `gsf`, `vending`).
     */
    suspend fun unblockHyperOsFcmAndCorePlay(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val steps = buildHyperOsFcmAndCorePlaySteps()
        val actionReport = runBatch(steps)

        // When running under Shizuku, also start the persistent uid=2000 Millet/Greezer Watchdog daemon
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(true)
        }

        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()
        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = verificationReport.isAndroidAutoInstalled,
        )
    }

    /**
     * Configures permissions, location access, Millet exemption, and push reconnect for microG
     * (`org.microg.gms` or `com.google.android.gms` microG `hw` build).
     */
    suspend fun configureMicrogEnvironment(targetPkg: String = MICROG_USER_PKG): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val milletRaw = adbSession.runShell("settings get system MILLET_NO_RESTRICT_APP").getOrNull()?.stdout.orEmpty()
        val mergedMillet = DiagnosticsParser.mergeMilletNoRestrictList(
            milletRaw,
            MILLET_PROTECTED_PACKAGES + targetPkg,
        )

        val steps = mutableListOf(
            CommandStepSpec("Pin microG in MILLET_NO_RESTRICT_APP", "settings put system MILLET_NO_RESTRICT_APP '$mergedMillet'"),
            CommandStepSpec("Disable Greezer GMS freeze", "dumpsys greezer IM GMS disable", optionalOrSystemLocked = true),
            CommandStepSpec("microG Doze whitelist", "dumpsys deviceidle whitelist +$targetPkg"),
            CommandStepSpec("microG RUN_ANY_IN_BACKGROUND", "cmd appops set $targetPkg RUN_ANY_IN_BACKGROUND allow"),
            CommandStepSpec("microG ACCESS_RESTRICTED_SETTINGS", "appops set $targetPkg ACCESS_RESTRICTED_SETTINGS allow", optionalOrSystemLocked = true),
            CommandStepSpec("microG SYSTEM_ALERT_WINDOW", "appops set $targetPkg SYSTEM_ALERT_WINDOW allow"),
            CommandStepSpec("microG FINE_LOCATION", "pm grant $targetPkg android.permission.ACCESS_FINE_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG COARSE_LOCATION", "pm grant $targetPkg android.permission.ACCESS_COARSE_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG BACKGROUND_LOCATION", "pm grant $targetPkg android.permission.ACCESS_BACKGROUND_LOCATION", optionalOrSystemLocked = true),
            CommandStepSpec("microG POST_NOTIFICATIONS", "pm grant $targetPkg android.permission.POST_NOTIFICATIONS", optionalOrSystemLocked = true),
            CommandStepSpec("microG READ_PHONE_STATE", "pm grant $targetPkg android.permission.READ_PHONE_STATE", optionalOrSystemLocked = true),
            CommandStepSpec("microG BLUETOOTH_CONNECT", "pm grant $targetPkg android.permission.BLUETOOTH_CONNECT", optionalOrSystemLocked = true),
            CommandStepSpec("microG BLUETOOTH_SCAN", "pm grant $targetPkg android.permission.BLUETOOTH_SCAN", optionalOrSystemLocked = true),
            CommandStepSpec("microG WRITE_SECURE_SETTINGS", "pm grant $targetPkg android.permission.WRITE_SECURE_SETTINGS", optionalOrSystemLocked = true),
            CommandStepSpec("Wake microG FCM/MCS socket", "am broadcast -a org.microg.gms.gcm.RECONNECT -p $targetPkg", optionalOrSystemLocked = true),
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
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(true)
        }
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()
        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = verificationReport.isAndroidAutoInstalled,
        )
    }

    /**
     * Deep non-root Android Auto system intervention via Shizuku / Wireless ADB (`uid=2000`):
     * - Unblocks FCM/Millet/Greezer
     * - Sets Play Store installer origin (`com.android.vending`)
     * - Grants all 15 runtime + 3 development permissions & HyperOS background/Restricted Settings rules
     * - Executes `cmd role set-bypassing-role-qualification true` + `SYSTEM_AUTOMOTIVE_PROJECTION` role grant
     * - Disables any mutable China GMS restriction overlays (`cmd overlay disable`)
     * - Associates paired Car Bluetooth MAC with `CompanionDeviceManager` automotive projection profile
     */
    suspend fun injectDeepAndroidAutoProjection(carBluetoothMac: String? = null): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }

        val aaPath = adbSession.runShell("pm path $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val aaInstalled = aaPath.contains("package:")
        check(aaInstalled) {
            "Android Auto ($ANDROID_AUTO_PKG) is not installed yet. Install it from Google Play or the APK installer first."
        }

        val steps = mutableListOf<CommandStepSpec>()
        steps.addAll(buildHyperOsFcmAndCorePlaySteps())
        steps.addAll(buildDeepAndroidAutoSteps(carBluetoothMac))

        val actionReport = runBatch(steps)
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(true)
        }
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = true,
        )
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
        val steps = listOf(
            CommandStepSpec("Force-stop stuck Android Auto session", "am force-stop $ANDROID_AUTO_PKG"),
            CommandStepSpec(
                "Clear CompanionDevice cache",
                "cmd companiondevice refresh-cache",
                optionalOrSystemLocked = true,
            ),
            CommandStepSpec(
                "Re-trigger FCM socket heartbeat",
                "am broadcast -a com.google.android.intent.action.GCM_RECONNECT",
                optionalOrSystemLocked = true,
            ),
        )
        runBatch(steps)
    }

    private suspend fun buildHyperOsFcmAndCorePlaySteps(): List<CommandStepSpec> {
        val milletRaw = adbSession.runShell("settings get system MILLET_NO_RESTRICT_APP").getOrNull()?.stdout.orEmpty()
        val mergedMillet = DiagnosticsParser.mergeMilletNoRestrictList(milletRaw, MILLET_PROTECTED_PACKAGES)

        val steps = mutableListOf(
            CommandStepSpec("Enable GMS", "pm enable com.google.android.gms"),
            CommandStepSpec("Install-existing GMS (user 0)", "cmd package install-existing --user 0 com.google.android.gms"),
            CommandStepSpec("Unhide GMS (user 0)", "cmd package unhide --user 0 com.google.android.gms", optionalOrSystemLocked = true),
            CommandStepSpec("Enable GSF", "pm enable com.google.android.gsf", optionalOrSystemLocked = true),
            CommandStepSpec("Install-existing GSF (user 0)", "cmd package install-existing --user 0 com.google.android.gsf", optionalOrSystemLocked = true),
            CommandStepSpec("Enable Google Play Store", "pm enable com.android.vending", optionalOrSystemLocked = true),
            CommandStepSpec("Install-existing Play Store (user 0)", "cmd package install-existing --user 0 com.android.vending", optionalOrSystemLocked = true),
            // Decisive HyperOS China Millet & Greezer unfreeze
            CommandStepSpec(
                label = "HyperOS MILLET_NO_RESTRICT_APP (GMS + AA + Maps)",
                command = "settings put system MILLET_NO_RESTRICT_APP '$mergedMillet'",
            ),
            CommandStepSpec(
                label = "Disable HyperOS Greezer China GMS Freeze",
                command = "dumpsys greezer IM GMS disable",
                optionalOrSystemLocked = true,
            ),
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
                label = "Reconnect FCM Push Socket (port 5228)",
                command = "am broadcast -a com.google.android.intent.action.GCM_RECONNECT",
                optionalOrSystemLocked = true,
            ),
        )

        // Exempt GMS UID from Data Saver / Xiaomi background socket restriction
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

        // 1. Mark Android Auto & Google Maps as installed from Google Play Store (`com.android.vending`)
        steps.add(
            CommandStepSpec(
                label = "Set Android Auto installer=com.android.vending",
                command = "pm set-installer $ANDROID_AUTO_PKG com.android.vending",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "Set Google Maps installer=com.android.vending",
                command = "pm set-installer $GOOGLE_MAPS_PKG com.android.vending",
                optionalOrSystemLocked = true,
            ),
        )

        // 2. Grant all 15 runtime permissions
        DANGEROUS_AA_PERMISSIONS.forEach { perm ->
            val shortName = perm.substringAfterLast('.')
            steps.add(CommandStepSpec("AA Grant $shortName", "pm grant $ANDROID_AUTO_PKG $perm"))
        }

        // 3. Grant development-flagged permissions allowed for uid=2000
        steps.add(CommandStepSpec("AA WRITE_SECURE_SETTINGS", "pm grant $ANDROID_AUTO_PKG android.permission.WRITE_SECURE_SETTINGS"))
        steps.add(CommandStepSpec("AA DUMP", "pm grant $ANDROID_AUTO_PKG android.permission.DUMP"))
        steps.add(CommandStepSpec("AA READ_LOGS", "pm grant $ANDROID_AUTO_PKG android.permission.READ_LOGS"))

        // 4. Special AppOps & Android 13–17 Restricted Settings unlock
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

        // 5. Battery whitelist, network policy, DND & MIUI Autostart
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

        // 6. Dynamic NotificationListener component grant
        val listenerComp = discoverNotificationListener(aaDump, ANDROID_AUTO_PKG)
        if (listenerComp != null) {
            steps.add(CommandStepSpec("AA Notification Listener", "cmd notification allow_listener $listenerComp"))
        }

        // 7. Disable any mutable China GMS restriction overlays (`CHANGE_OVERLAY_PACKAGES` held by uid=2000)
        val overlayOut = adbSession.runShell("cmd overlay list").getOrNull()?.stdout.orEmpty()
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

        // 8. Shell Role Qualification Bypass (`BYPASS_ROLE_QUALIFICATION` + `MANAGE_ROLE_HOLDERS` held by com.android.shell)
        steps.add(
            CommandStepSpec(
                label = "Enable Role Qualification Bypass (uid=2000)",
                command = "cmd role set-bypassing-role-qualification true",
                optionalOrSystemLocked = true,
            ),
        )
        steps.add(
            CommandStepSpec(
                label = "Grant SYSTEM_AUTOMOTIVE_PROJECTION Role",
                command = "cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION $ANDROID_AUTO_PKG",
                optionalOrSystemLocked = true,
            ),
        )

        // 9. CompanionDeviceManager Automotive Projection Association (`MANAGE_COMPANION_DEVICES` held by com.android.shell)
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
        val userPath = adbSession.runShell("pm path $MICROG_USER_PKG").getOrNull()?.stdout.orEmpty()
        val pkg = if (userPath.contains("package:")) MICROG_USER_PKG else "com.google.android.gms"
        val res = adbSession.runShell("cmd package resolve-activity --brief $pkg").getOrNull()?.stdout.orEmpty()
        val comp = res.lineSequence().lastOrNull { it.contains("/") }?.trim()
        if (!comp.isNullOrBlank()) {
            val start = adbSession.runShell("am start -n $comp").getOrNull()
            if (start != null && start.isSuccess && !start.stdout.contains("Error", ignoreCase = true)) {
                return@runCatching "Opened microG Settings."
            }
        }
        val settingsAct = adbSession.runShell("am start -n $pkg/org.microg.gms.ui.SettingsActivity").getOrNull()
        if (settingsAct != null && settingsAct.isSuccess && !settingsAct.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened microG Settings."
        }
        error("Could not launch microG Settings ($pkg).")
    }

    suspend fun rollbackChanges(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Shizuku or Wireless ADB is not connected." }
        if (adbSession.activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            adbSession.setShizukuHyperOsFcmGuard(false)
        }
        val steps = listOf(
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
                results.add(
                    CommandItemResult(
                        label = spec.label,
                        command = spec.command,
                        status = CommandItemStatus.FAILED,
                        detail = res.exceptionOrNull()?.message ?: "Execution error",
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
                out.contains("fixed by system", ignoreCase = true)

            val status = when {
                shell.isXiaomiSecuritySettingsBlocked -> {
                    securityBlockedAny = true
                    CommandItemStatus.BLOCKED_SECURITY_SETTINGS
                }
                shell.isSuccess && !out.contains("Exception", ignoreCase = true) && !out.contains("Error:", ignoreCase = true) && !out.contains("Failure:", ignoreCase = true) -> {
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
        const val MICROG_USER_PKG = "org.microg.gms"
        const val CARWITH_PKG = "com.miui.carlink"

        private val MAC_ADDRESS_REGEX = Regex("""^[0-9A-F]{2}(:[0-9A-F]{2}){5}$""")

        val MILLET_PROTECTED_PACKAGES = listOf(
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            ANDROID_AUTO_PKG,
            GOOGLE_MAPS_PKG,
            MICROG_USER_PKG,
        )

        val DANGEROUS_AA_PERMISSIONS: List<String> = DeepAdbDiagnosticsEngine.EXPECTED_RUNTIME_PERMISSIONS
    }
}
