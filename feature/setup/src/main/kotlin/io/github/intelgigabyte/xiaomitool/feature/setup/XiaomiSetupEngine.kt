package io.github.intelgigabyte.xiaomitool.feature.setup

import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepAdbDiagnosticsEngine
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DeepDiagnosticsReport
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
 * Real ADB shell execution engine for Xiaomi & Redmi China ROMs:
 * - Step 2: Waking & optimizing dormant native GMS / GSF / Google Play Store (`Strategy A`).
 * - Step 3: Granting all ADB-allowed runtime/development permissions & HyperOS background rules to Android Auto.
 * - Step 4: Empirically probing `SYSTEM_AUTOMOTIVE_PROJECTION` and verifying real OS state via `dumpsys`.
 */
@Singleton
class XiaomiSetupEngine @Inject constructor(
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
) {
    /**
     * Step 2 dedicated action: enables and optimizes native GMS, GSF, and Google Play Store
     * for User 0 so the user can sign in to Google, use Google Maps/Fused Location, and install
     * official Android Auto from Google Play.
     */
    suspend fun enableNativeGmsAndVerify(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val steps = buildNativeGmsSteps()
        val actionReport = runBatch(steps)
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = verificationReport.isAndroidAutoInstalled,
        )
    }

    /**
     * Step 3 dedicated action: ensures native GMS is enabled, verifies Android Auto is installed,
     * grants all 15 runtime permissions + development permissions + Android 13–17 Restricted Settings
     * + HyperOS background/Doze/NotificationListener rules, probes `SYSTEM_AUTOMOTIVE_PROJECTION`,
     * and re-queries the OS to confirm real effect.
     */
    suspend fun configureAndroidAutoAndVerify(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val aaPath = adbSession.runShell("pm path $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val aaInstalled = aaPath.contains("package:")
        check(aaInstalled) {
            "Android Auto ($ANDROID_AUTO_PKG) is not installed yet. Enable GMS in Step 2 and install Android Auto from Google Play first."
        }

        val steps = mutableListOf<CommandStepSpec>()
        steps.addAll(buildNativeGmsSteps())
        steps.addAll(buildAndroidAutoSteps())

        val actionReport = runBatch(steps)
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = true,
        )
    }

    /**
     * Combined flow: runs Step 2 (GMS) and, if Android Auto is already installed, Step 3 (AA).
     */
    suspend fun runFullAutoSetup(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val steps = mutableListOf<CommandStepSpec>()
        steps.addAll(buildNativeGmsSteps())

        val aaPath = adbSession.runShell("pm path $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val aaInstalled = aaPath.contains("package:")
        if (aaInstalled) {
            steps.addAll(buildAndroidAutoSteps())
        }

        val actionReport = runBatch(steps)
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = aaInstalled,
        )
    }

    private fun buildNativeGmsSteps(): List<CommandStepSpec> = listOf(
        CommandStepSpec("Enable GMS", "pm enable com.google.android.gms"),
        CommandStepSpec("Install-existing GMS (user 0)", "cmd package install-existing --user 0 com.google.android.gms"),
        CommandStepSpec("Enable GSF", "pm enable com.google.android.gsf"),
        CommandStepSpec("Install-existing GSF (user 0)", "cmd package install-existing --user 0 com.google.android.gsf"),
        CommandStepSpec("Enable Play Store", "pm enable com.android.vending"),
        CommandStepSpec("Install-existing Play Store (user 0)", "cmd package install-existing --user 0 com.android.vending"),
        CommandStepSpec("GMS Doze whitelist", "dumpsys deviceidle whitelist +com.google.android.gms"),
        CommandStepSpec("GMS background run", "cmd appops set com.google.android.gms RUN_ANY_IN_BACKGROUND allow"),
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
    )

    private suspend fun buildAndroidAutoSteps(): List<CommandStepSpec> {
        val steps = mutableListOf<CommandStepSpec>()

        DANGEROUS_AA_PERMISSIONS.forEach { perm ->
            val shortName = perm.substringAfterLast('.')
            steps.add(CommandStepSpec("AA Grant $shortName", "pm grant $ANDROID_AUTO_PKG $perm"))
        }

        // Development-flagged permissions (grantable by shell uid 2000)
        steps.add(CommandStepSpec("AA WRITE_SECURE_SETTINGS", "pm grant $ANDROID_AUTO_PKG android.permission.WRITE_SECURE_SETTINGS"))
        steps.add(CommandStepSpec("AA DUMP", "pm grant $ANDROID_AUTO_PKG android.permission.DUMP"))
        steps.add(CommandStepSpec("AA READ_LOGS", "pm grant $ANDROID_AUTO_PKG android.permission.READ_LOGS"))

        // Special AppOps & Android 13–17 sideload Restricted Settings unlock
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

        // Battery whitelist, DND & MIUI Autostart
        steps.add(CommandStepSpec("AA Doze whitelist", "dumpsys deviceidle whitelist +$ANDROID_AUTO_PKG"))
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

        // Dynamic NotificationListener component discovery
        val listenerComp = discoverNotificationListener(ANDROID_AUTO_PKG)
        if (listenerComp != null) {
            steps.add(CommandStepSpec("AA Notification Listener", "cmd notification allow_listener $listenerComp"))
        }

        // Probe SYSTEM_AUTOMOTIVE_PROJECTION role (locked with systemOnly="true" on stock CN ROMs)
        steps.add(
            CommandStepSpec(
                label = "Probe Role SYSTEM_AUTOMOTIVE_PROJECTION",
                command = "cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION $ANDROID_AUTO_PKG",
                optionalOrSystemLocked = true,
            ),
        )

        return steps
    }

    suspend fun launchAndroidAuto(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        // 1. Try standard Android Auto companion settings intent action
        val actionIntent = adbSession.runShell(
            "am start -a com.google.android.projection.gearhead.SETTINGS -p $ANDROID_AUTO_PKG",
        ).getOrNull()
        if (actionIntent != null && actionIntent.isSuccess && !actionIntent.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened Android Auto settings."
        }

        // 2. Try known companion settings activity
        val knownActivity = adbSession.runShell(
            "am start -n $ANDROID_AUTO_PKG/com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity",
        ).getOrNull()
        if (knownActivity != null && knownActivity.isSuccess && !knownActivity.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching "Opened Android Auto settings."
        }

        // 3. Dynamically discover any exported SettingsActivity inside gearhead from dumpsys
        val dump = adbSession.runShell("dumpsys package $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val dynamicComp = Regex("""$ANDROID_AUTO_PKG/[A-Za-z0-9._$]*SettingsActivity""").find(dump)?.value
        if (dynamicComp != null) {
            val dynRes = adbSession.runShell("am start -n $dynamicComp").getOrNull()
            if (dynRes != null && dynRes.isSuccess && !dynRes.stdout.contains("Error", ignoreCase = true)) {
                return@runCatching "Opened $dynamicComp."
            }
        }

        // 4. Fallback to system App Info screen for Android Auto
        val appDetails = adbSession.runShell(
            "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$ANDROID_AUTO_PKG",
        ).getOrThrow()
        if (!appDetails.isSuccess) {
            error(appDetails.stdout.ifBlank { "Could not open Android Auto." })
        }
        "Opened Android Auto system info."
    }

    suspend fun launchXiaomiCarWith(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val resolved = adbSession.runShell("cmd package resolve-activity --brief $CARWITH_PKG").getOrNull()?.stdout.orEmpty()
        val comp = resolved.lineSequence().lastOrNull { it.contains("/") }?.trim()
        if (!comp.isNullOrBlank()) {
            val startRes = adbSession.runShell("am start -n $comp").getOrNull()
            if (startRes != null && startRes.isSuccess && !startRes.stdout.contains("Error", ignoreCase = true)) {
                return@runCatching "Opened Xiaomi CarWith."
            }
        }
        val fallback = adbSession.runShell(
            "am start -a android.settings.APPLICATION_DETAILS_SETTINGS -d package:$CARWITH_PKG",
        ).getOrThrow()
        if (!fallback.isSuccess) {
            error(fallback.stdout.ifBlank { "Could not open Xiaomi CarWith ($CARWITH_PKG)." })
        }
        "Opened Xiaomi CarWith settings."
    }

    suspend fun rollbackChanges(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val steps = listOf(
            CommandStepSpec("Remove AA Doze whitelist", "dumpsys deviceidle whitelist -$ANDROID_AUTO_PKG", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA background op", "cmd appops set $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND default", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA restricted settings op", "appops set $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS default", optionalOrSystemLocked = true),
            CommandStepSpec("Reset AA alert window op", "appops set $ANDROID_AUTO_PKG SYSTEM_ALERT_WINDOW default", optionalOrSystemLocked = true),
            CommandStepSpec("Remove GMS Doze whitelist", "dumpsys deviceidle whitelist -com.google.android.gms", optionalOrSystemLocked = true),
        )
        runBatch(steps)
    }

    private suspend fun discoverNotificationListener(targetPkg: String): String? {
        val res = adbSession.runShell("dumpsys package $targetPkg").getOrNull()?.stdout.orEmpty()
        val match = Regex("""$targetPkg/[A-Za-z0-9._$]*NotificationListener[A-Za-z0-9._$]*""")
            .find(res)
            ?: Regex("""$targetPkg/[A-Za-z0-9._$]*ListenerService[A-Za-z0-9._$]*""").find(res)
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
                shell.isSuccess && !out.contains("Exception", ignoreCase = true) && !out.contains("Error:", ignoreCase = true) -> {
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
        const val CARWITH_PKG = "com.miui.carlink"

        val DANGEROUS_AA_PERMISSIONS: List<String> = DeepAdbDiagnosticsEngine.EXPECTED_RUNTIME_PERMISSIONS
    }
}
