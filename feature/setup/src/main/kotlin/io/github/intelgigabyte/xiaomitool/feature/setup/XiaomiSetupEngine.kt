package io.github.intelgigabyte.xiaomitool.feature.setup

import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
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

/**
 * Real ADB shell execution engine for Strategy A (native GMS), Android Auto permissions matrix,
 * HyperOS background/autostart rules, launching AA, and reversible rollback.
 */
@Singleton
class XiaomiSetupEngine @Inject constructor(
    private val adbSession: AdbSessionRepository,
) {
    suspend fun enableNativeGms(): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }
        val steps = listOf(
            "Enable GMS" to "pm enable com.google.android.gms",
            "Install-existing GMS (user 0)" to "cmd package install-existing --user 0 com.google.android.gms",
            "Enable GSF" to "pm enable com.google.android.gsf",
            "Install-existing GSF (user 0)" to "cmd package install-existing --user 0 com.google.android.gsf",
            "Enable Play Store" to "pm enable com.android.vending",
            "Install-existing Play Store (user 0)" to "cmd package install-existing --user 0 com.android.vending",
            "GMS Doze whitelist" to "dumpsys deviceidle whitelist +com.google.android.gms",
            "GMS background run" to "cmd appops set com.google.android.gms RUN_ANY_IN_BACKGROUND allow",
            "GMS MIUI Autostart" to "cmd appops set com.google.android.gms 10008 allow",
        )
        runBatch(steps)
    }

    suspend fun applyAndroidAutoPermissions(
        targetPkg: String = ANDROID_AUTO_PKG,
    ): Result<BatchActionReport> = runCatching {
        check(adbSession.isConnected) { "Wireless ADB is not connected." }

        val checkInstalled = adbSession.runShell("pm path $targetPkg").getOrThrow()
        if (!checkInstalled.isSuccess || !checkInstalled.stdout.contains("package:")) {
            error("Android Auto ($targetPkg) is not installed yet. Install it in Step 6 first.")
        }

        val steps = mutableListOf<Pair<String, String>>()

        // 1. Dangerous runtime permissions for Android Auto
        DANGEROUS_AA_PERMISSIONS.forEach { perm ->
            val shortName = perm.substringAfterLast('.')
            steps.add("Grant $shortName" to "pm grant $targetPkg $perm")
        }

        // 2. Location permissions on GMS (for Fused Location Provider)
        steps.add("GMS ACCESS_FINE_LOCATION" to "pm grant com.google.android.gms android.permission.ACCESS_FINE_LOCATION")
        steps.add("GMS ACCESS_BACKGROUND_LOCATION" to "pm grant com.google.android.gms android.permission.ACCESS_BACKGROUND_LOCATION")

        // 3. Development-flagged permissions
        steps.add("Grant WRITE_SECURE_SETTINGS" to "pm grant $targetPkg android.permission.WRITE_SECURE_SETTINGS")
        steps.add("Grant DUMP" to "pm grant $targetPkg android.permission.DUMP")
        steps.add("Grant READ_LOGS" to "pm grant $targetPkg android.permission.READ_LOGS")

        // 4. Special AppOps & Android 13-15 sideload Restricted Settings unlock
        steps.add("Unlock ACCESS_RESTRICTED_SETTINGS" to "appops set $targetPkg ACCESS_RESTRICTED_SETTINGS allow")
        steps.add("Allow SYSTEM_ALERT_WINDOW" to "appops set $targetPkg SYSTEM_ALERT_WINDOW allow")
        steps.add("Allow WRITE_SETTINGS" to "appops set $targetPkg WRITE_SETTINGS allow")
        steps.add("Allow GET_USAGE_STATS" to "appops set $targetPkg GET_USAGE_STATS allow")
        steps.add("Allow RUN_ANY_IN_BACKGROUND" to "cmd appops set $targetPkg RUN_ANY_IN_BACKGROUND allow")

        // 5. Battery whitelist, DND & MIUI Autostart
        steps.add("Doze battery whitelist" to "dumpsys deviceidle whitelist +$targetPkg")
        steps.add("Allow Do Not Disturb" to "cmd notification allow_dnd $targetPkg")
        steps.add("MIUI Autostart (op 10008)" to "cmd appops set $targetPkg 10008 allow")

        // 6. Discover NotificationListener component dynamically and allow it
        val listenerComp = discoverNotificationListener(targetPkg)
        if (listenerComp != null) {
            steps.add("Allow Notification Listener" to "cmd notification allow_listener $listenerComp")
        }

        // 7. Empirically test SYSTEM_AUTOMOTIVE_PROJECTION role (often blocked on CN GmsCnConfigOverlay)
        steps.add(
            "Role SYSTEM_AUTOMOTIVE_PROJECTION" to
                "cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION $targetPkg",
        )

        runBatch(steps)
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
                out.contains("Neither user 2000", ignoreCase = true)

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

        val DANGEROUS_AA_PERMISSIONS = listOf(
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
