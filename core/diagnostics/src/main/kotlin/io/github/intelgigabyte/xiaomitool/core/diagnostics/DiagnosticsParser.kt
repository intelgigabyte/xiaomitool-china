package io.github.intelgigabyte.xiaomitool.core.diagnostics

enum class RomVariant {
    CHINA,
    GLOBAL,
    UNKNOWN,
}

enum class GmsPresence {
    PRIVILEGED_ENABLED,
    PRIVILEGED_DISABLED_OR_HIDDEN,
    USER_INSTALLED,
    ABSENT,
}

enum class RecommendedStrategy {
    STRATEGY_A_NATIVE_GMS,
    STRATEGY_B_MICROG_EXPERIMENTAL,
    UNSUPPORTED_NEEDS_INVESTIGATION,
}

data class GmsPackageStatus(
    val presence: GmsPresence,
    val versionName: String? = null,
    val isSystem: Boolean = false,
    val isPrivileged: Boolean = false,
    val isEnabled: Boolean = false,
)

data class DeviceDiagnosticsReport(
    val model: String,
    val manufacturer: String,
    val androidApiLevel: Int,
    val osVersionName: String,
    val romVariant: RomVariant,
    val gmsStatus: GmsPackageStatus,
    val recommendedStrategy: RecommendedStrategy,
)

/**
 * Pure Kotlin parsers for ADB / Android system properties and `dumpsys package` output.
 */
object DiagnosticsParser {

    fun detectRomVariant(
        regionProp: String?,
        modDeviceProp: String?,
        incrementalVersion: String?,
    ): RomVariant {
        val region = regionProp?.trim().orEmpty()
        val mod = modDeviceProp?.trim().orEmpty()
        val inc = incrementalVersion?.trim().orEmpty()

        if (mod.endsWith("_global", ignoreCase = true) ||
            mod.endsWith("_eea_global", ignoreCase = true) ||
            inc.contains("MIXM", ignoreCase = true) ||
            inc.contains("EUXM", ignoreCase = true)
        ) {
            return RomVariant.GLOBAL
        }
        if (region.equals("CN", ignoreCase = true) ||
            inc.contains("CNXM", ignoreCase = true) ||
            (mod.isNotEmpty() && !mod.contains("global", ignoreCase = true))
        ) {
            return RomVariant.CHINA
        }
        return RomVariant.UNKNOWN
    }

    /**
     * Parses `dumpsys package <pkg>` specifically targeting **`User 0:`** so Xiaomi Dual Apps
     * (`User 999: ... installed=false enabled=0`) never produces false disabled/hidden results.
     */
    fun parseGmsDumpsys(dumpsysOutput: String): GmsPackageStatus {
        if (dumpsysOutput.isBlank() ||
            dumpsysOutput.contains("Unable to find package", ignoreCase = true)
        ) {
            return GmsPackageStatus(presence = GmsPresence.ABSENT)
        }

        // Ignore trailing "Hidden system packages:" section when reading User 0 active state
        val activeSection = dumpsysOutput.substringBefore("Hidden system packages:")

        val versionMatch = Regex("""versionName=([^\s]+)""").find(activeSection)
            ?: Regex("""versionName=([^\s]+)""").find(dumpsysOutput)
        val versionName = versionMatch?.groupValues?.getOrNull(1)

        val pkgFlagsLine = Regex("""pkgFlags=\[\s*([^\]]+)\s*]""").find(activeSection)
            ?.groupValues?.getOrNull(1)
            ?: Regex("""flags=\[\s*([^\]]+)\s*]""").find(activeSection)?.groupValues?.getOrNull(1)
            ?: ""
        val privateFlagsLine = Regex("""privateFlags=\[\s*([^\]]+)\s*]""").find(activeSection)
            ?.groupValues?.getOrNull(1)
            ?: ""

        val isSystem = pkgFlagsLine.contains("SYSTEM")
        val isPrivileged = pkgFlagsLine.contains("PRIVILEGED") || privateFlagsLine.contains("PRIVILEGED")

        // Scope enabled/installed/hidden parsing strictly to User 0 when multi-user lines exist
        val user0Line = Regex("""(?m)^\s*User 0:.*$""").find(activeSection)?.value
        val targetUserScope = user0Line ?: activeSection

        val enabledState = Regex("""enabled=(\d+)""").find(targetUserScope)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val isInstalledForUser0 = !targetUserScope.contains("installed=false")
        val isHiddenForUser0 = targetUserScope.contains("hidden=true")

        // If a non-system package is uninstalled for User 0 (e.g. only left in User 999), treat as ABSENT
        if (!isSystem && !isInstalledForUser0) {
            return GmsPackageStatus(presence = GmsPresence.ABSENT)
        }

        // In Android PackageManager: enabled=0 (DEFAULT) or enabled=1 (ENABLED); 2/3/4 are disabled states
        val isEnabled = isInstalledForUser0 &&
            !isHiddenForUser0 &&
            (enabledState == null || enabledState == 0 || enabledState == 1)

        val presence = when {
            isSystem && isPrivileged && isEnabled -> GmsPresence.PRIVILEGED_ENABLED
            isSystem && isPrivileged -> GmsPresence.PRIVILEGED_DISABLED_OR_HIDDEN
            else -> GmsPresence.USER_INSTALLED
        }

        return GmsPackageStatus(
            presence = presence,
            versionName = versionName,
            isSystem = isSystem,
            isPrivileged = isPrivileged,
            isEnabled = isEnabled,
        )
    }

    fun recommendStrategy(gmsStatus: GmsPackageStatus): RecommendedStrategy {
        return when (gmsStatus.presence) {
            GmsPresence.PRIVILEGED_ENABLED,
            GmsPresence.PRIVILEGED_DISABLED_OR_HIDDEN,
            -> RecommendedStrategy.STRATEGY_A_NATIVE_GMS
            GmsPresence.USER_INSTALLED,
            GmsPresence.ABSENT,
            -> RecommendedStrategy.STRATEGY_B_MICROG_EXPERIMENTAL
        }
    }

    /**
     * Parses `dumpsys package <pkg>` to count how many permissions in [expectedPermissions]
     * are actually reported as `granted=true` by Android's PackageManagerService for User 0.
     */
    fun parseGrantedPermissions(
        dumpsysPackageOutput: String,
        expectedPermissions: List<String>,
    ): Pair<Int, List<String>> {
        if (dumpsysPackageOutput.isBlank() || expectedPermissions.isEmpty()) {
            return 0 to expectedPermissions
        }
        // Slice before User 999 if present so User 999's ungranted runtime permissions don't overwrite User 0
        val user0Section = dumpsysPackageOutput.substringBefore("User 999:")
        val grantedSet = mutableSetOf<String>()
        val permLineRegex = Regex("""(android\.permission\.[A-Z0-9_]+)\s*:\s*granted\s*=\s*(true|false)""")
        permLineRegex.findAll(user0Section).forEach { match ->
            val permName = match.groupValues[1]
            val granted = match.groupValues[2].equals("true", ignoreCase = true)
            if (granted) {
                grantedSet.add(permName)
            }
        }
        val missing = expectedPermissions.filterNot { it in grantedSet }
        return (expectedPermissions.size - missing.size) to missing
    }

    /**
     * Parses `appops get <pkg> <op>` output to verify whether the op is effectively allowed.
     */
    fun parseAppOpAllowed(appopsGetOutput: String): Boolean {
        val text = appopsGetOutput.trim().lowercase()
        if (text.isEmpty() || text.contains("no operations") || text.contains("unknown operation")) {
            return false
        }
        val line = text.lineSequence().firstOrNull { it.contains(":") } ?: text
        if (line.contains(": ignore") || line.contains(": deny") || line.contains(": errored") || line.contains(": default")) {
            return false
        }
        return line.contains(": allow")
    }

    /**
     * Detects Xiaomi Dual Apps (user 999 / clone user) conflicts involving Android Auto or Google Maps.
     */
    fun parseDualAppsConflict(
        pmListUsersOutput: String,
        dualUserPackagesOutput: String,
    ): Boolean {
        val hasDualUser = pmListUsersOutput.contains("UserInfo{999:") ||
            pmListUsersOutput.contains("XSpace", ignoreCase = true)
        if (!hasDualUser) return false
        return dualUserPackagesOutput.contains("com.google.android.projection.gearhead") ||
            dualUserPackagesOutput.contains("com.google.android.apps.maps")
    }
}
