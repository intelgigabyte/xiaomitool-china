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
    val totalCount: Int get() = results.size
}

data class AutoSetupOutcome(
    val actionReport: BatchActionReport,
    val verificationReport: DeepDiagnosticsReport,
    val androidAutoInstalled: Boolean,
)

/**
 * Real ADB shell execution engine for Strategy A (native GMS), Android Auto permissions matrix,
 * HyperOS background/autostart rules, post-execution OS verification, launching AA/CarWith,
 * and reversible rollback.
 */
@Singleton
class XiaomiSetupEngine @Inject constructor(
    private val adbSession: AdbSessionRepository,
    private val deepDiagnostics: DeepAdbDiagnosticsEngine,
) {
    /**
     * One-tap flow: enables dormant native GMS/GSF/Play Store, applies every ADB-grantable
     * permission and HyperOS rule to Android Auto (when installed), probes the automotive role,
     * and immediately re-queries the OS via [DeepAdbDiagnosticsEngine] to verify real effects.
     */
    suspend fun runFullAutoSetup(): Result<AutoSetupOutcome> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val steps = mutableListOf(
            "Enable GMS" to "pm enable com.google.android.gms",
            "Install-existing GMS (user 0)" to "cmd package install-existing --user 0 com.google.android.gms",
            "Enable GSF" to "pm enable com.google.android.gsf",
            "Install-existing GSF (user 0)" to "cmd package install-existing --user 0 com.google.android.gsf",
            "Enable Play Store" to "pm enable com.android.vending",
            "Install-existing Play Store (user 0)" to "cmd package install-existing --user 0 com.android.vending",
            "GMS Doze whitelist" to "dumpsys deviceidle whitelist +com.google.android.gms",
            "GMS background run" to "cmd appops set com.google.android.gms RUN_ANY_IN_BACKGROUND allow",
            "GMS MIUI Autostart" to "cmd appops set com.google.android.gms 10008 allow",
            "GMS ACCESS_FINE_LOCATION" to "pm grant com.google.android.gms android.permission.ACCESS_FINE_LOCATION",
            "GMS ACCESS_BACKGROUND_LOCATION" to "pm grant com.google.android.gms android.permission.ACCESS_BACKGROUND_LOCATION",
        )

        val aaPath = adbSession.runShell("pm path $ANDROID_AUTO_PKG").getOrNull()?.stdout.orEmpty()
        val aaInstalled = aaPath.contains("package:")

        if (aaInstalled) {
            DANGEROUS_AA_PERMISSIONS.forEach { perm ->
                val shortName = perm.substringAfterLast('.')
                steps.add("AA Grant $shortName" to "pm grant $ANDROID_AUTO_PKG $perm")
            }

            // Development-flagged permissions
            steps.add("AA WRITE_SECURE_SETTINGS" to "pm grant $ANDROID_AUTO_PKG android.permission.WRITE_SECURE_SETTINGS")
            steps.add("AA DUMP" to "pm grant $ANDROID_AUTO_PKG android.permission.DUMP")
            steps.add("AA READ_LOGS" to "pm grant $ANDROID_AUTO_PKG android.permission.READ_LOGS")

            // Special AppOps & Android 13–17 sideload Restricted Settings unlock
            steps.add("AA ACCESS_RESTRICTED_SETTINGS" to "appops set $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS allow")
            steps.add("AA SYSTEM_ALERT_WINDOW" to "appops set $ANDROID_AUTO_PKG SYSTEM_ALERT_WINDOW allow")
            steps.add("AA WRITE_SETTINGS" to "appops set $ANDROID_AUTO_PKG WRITE_SETTINGS allow")
            steps.add("AA GET_USAGE_STATS" to "appops set $ANDROID_AUTO_PKG GET_USAGE_STATS allow")
            steps.add("AA RUN_ANY_IN_BACKGROUND" to "cmd appops set $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND allow")

            // Battery whitelist, DND & MIUI Autostart
            steps.add("AA Doze whitelist" to "dumpsys deviceidle whitelist +$ANDROID_AUTO_PKG")
            steps.add("AA Do Not Disturb" to "cmd notification allow_dnd $ANDROID_AUTO_PKG")
            steps.add("AA MIUI Autostart (op 10008)" to "cmd appops set $ANDROID_AUTO_PKG 10008 allow")

            // Dynamic NotificationListener component discovery
            val listenerComp = discoverNotificationListener(ANDROID_AUTO_PKG)
            if (listenerComp != null) {
                steps.add("AA Notification Listener" to "cmd notification allow_listener $listenerComp")
            }

            // Empirically attempt SYSTEM_AUTOMOTIVE_PROJECTION role (normally blocked by systemOnly="true" on CN ROM)
            steps.add(
                "Role SYSTEM_AUTOMOTIVE_PROJECTION" to
                    "cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION $ANDROID_AUTO_PKG",
            )
        }

        val actionReport = runBatch(steps)
        val verificationReport = deepDiagnostics.runFullDiagnostics().getOrThrow()

        AutoSetupOutcome(
            actionReport = actionReport,
            verificationReport = verificationReport,
            androidAutoInstalled = aaInstalled,
        )
    }

    suspend fun launchAndroidAuto(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val direct = adbSession.runShell(
            "am start -n com.google.android.projection.gearhead/com.google.android.projection.gearhead.companion.settings.DefaultSettingsActivity",
        ).getOrThrow()
        if (direct.isSuccess && !direct.stdout.contains("Error", ignoreCase = true)) {
            return@runCatching direct.stdout.ifBlank { "Launched Android Auto settings." }
        }
        val fallback = adbSession.runShell(
            "monkey -p $ANDROID_AUTO_PKG -c android.intent.category.LAUNCHER 1",
        ).getOrThrow()
        if (!fallback.isSuccess) {
            error(fallback.stdout.ifBlank { "Could not launch Android Auto." })
        }
        fallback.stdout.ifBlank { "Launched Android Auto." }
    }

    suspend fun launchXiaomiCarWith(): Result<String> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val res = adbSession.runShell(
            "monkey -p $CARWITH_PKG -c android.intent.category.LAUNCHER 1",
        ).getOrThrow()
        if (!res.isSuccess) {
            error(res.stdout.ifBlank { "Could not launch Xiaomi CarWith ($CARWITH_PKG)." })
        }
        res.stdout.ifBlank { "Launched Xiaomi CarWith." }
    }

    suspend fun rollbackChanges(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val steps = listOf(
            "Remove AA Doze whitelist" to "dumpsys deviceidle whitelist -$ANDROID_AUTO_PKG",
            "Reset AA background op" to "cmd appops set $ANDROID_AUTO_PKG RUN_ANY_IN_BACKGROUND default",
            "Reset AA restricted settings op" to "appops set $ANDROID_AUTO_PKG ACCESS_RESTRICTED_SETTINGS default",
            "Reset AA alert window op" to "appops set $ANDROID_AUTO_PKG SYSTEM_ALERT_WINDOW default",
            "Remove GMS Doze whitelist" to "dumpsys deviceidle whitelist -com.google.android.gms",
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

    private suspend fun runBatch(steps: List<Pair<String, String>>): BatchActionReport {
        val results = mutableListOf<CommandItemResult>()
        var securityBlockedAny = false

        for ((label, cmd) in steps) {
            val res = adbSession.runShell(cmd)
            if (res.isFailure) {
                results.add(
                    CommandItemResult(
                        label = label,
                        command = cmd,
                        status = CommandItemStatus.FAILED,
                        detail = res.exceptionOrNull()?.message ?: "Execution error",
                    ),
                )
                continue
            }
            val shell = res.getOrThrow()
            val out = shell.stdout.ifBlank { shell.stderr }.trim()
            val isRoleOrPrivBlocked = out.contains("not a valid role", ignoreCase = true) ||
                out.contains("Cannot add role holder", ignoreCase = true) ||
                out.contains("is not a changeable permission", ignoreCase = true) ||
                out.contains("Unknown permission", ignoreCase = true) ||
                out.contains("Neither user 2000", ignoreCase = true) ||
                out.contains("systemOnly", ignoreCase = true)

            val status = when {
                shell.isXiaomiSecuritySettingsBlocked -> {
                    securityBlockedAny = true
                    CommandItemStatus.BLOCKED_SECURITY_SETTINGS
                }
                shell.isSuccess && !out.contains("Exception", ignoreCase = true) && !out.contains("Error:", ignoreCase = true) -> {
                    CommandItemStatus.SUCCESS
                }
                isRoleOrPrivBlocked -> CommandItemStatus.SYSTEM_RESTRICTED
                else -> CommandItemStatus.FAILED
            }

            results.add(
                CommandItemResult(
                    label = label,
                    command = cmd,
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
