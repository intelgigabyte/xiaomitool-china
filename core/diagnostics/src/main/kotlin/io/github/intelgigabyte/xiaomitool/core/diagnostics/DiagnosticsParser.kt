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

    fun parseGmsDumpsys(dumpsysOutput: String): GmsPackageStatus {
        if (dumpsysOutput.isBlank() ||
            dumpsysOutput.contains("Unable to find package", ignoreCase = true)
        ) {
            return GmsPackageStatus(presence = GmsPresence.ABSENT)
        }

        val versionMatch = Regex("""versionName=([^\s]+)""").find(dumpsysOutput)
        val versionName = versionMatch?.groupValues?.getOrNull(1)

        val pkgFlagsLine = Regex("""pkgFlags=\[\s*([^\]]+)\s*]""").find(dumpsysOutput)
            ?.groupValues?.getOrNull(1)
            ?: Regex("""flags=\[\s*([^\]]+)\s*]""").find(dumpsysOutput)?.groupValues?.getOrNull(1)
            ?: ""
        val privateFlagsLine = Regex("""privateFlags=\[\s*([^\]]+)\s*]""").find(dumpsysOutput)
            ?.groupValues?.getOrNull(1)
            ?: ""

        val isSystem = pkgFlagsLine.contains("SYSTEM")
        val isPrivileged = pkgFlagsLine.contains("PRIVILEGED") || privateFlagsLine.contains("PRIVILEGED")

        // In dumpsys package, enabled=0 (DEFAULT) or enabled=1 (ENABLED); 2/3/4 are disabled states;
        // installed=false or hidden=true indicates uninstalled/hidden for user 0.
        val enabledState = Regex("""enabled=(\d+)""").find(dumpsysOutput)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val isHidden = dumpsysOutput.contains("hidden=true") || dumpsysOutput.contains("installed=false")
        val isEnabled = !isHidden && (enabledState == null || enabledState == 0 || enabledState == 1)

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
     * are actually reported as `granted=true` by Android's PackageManagerService.
     */
    fun parseGrantedPermissions(
        dumpsysPackageOutput: String,
        expectedPermissions: List<String>,
    ): Pair<Int, List<String>> {
        if (dumpsysPackageOutput.isBlank() || expectedPermissions.isEmpty()) {
            return 0 to expectedPermissions
        }
        val grantedSet = mutableSetOf<String>()
        val permLineRegex = Regex("""(android\.permission\.[A-Z0-9_]+)\s*:\s*granted\s*=\s*(true|false)""")
        permLineRegex.findAll(dumpsysPackageOutput).forEach { match ->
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
