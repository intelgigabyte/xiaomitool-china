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

data class FcmProbeStatus(
    val connected: Boolean,
    val endpointSummary: String,
    val hasErrIoFin: Boolean = false,
)

data class PairedBluetoothDevice(
    val macAddress: String,
    val name: String,
)

data class CnOverlayInspectResult(
    val mutableOverlays: List<String>,
    val staticOverlays: List<String>,
) {
    val hasAnyCnOverlay: Boolean get() = mutableOverlays.isNotEmpty() || staticOverlays.isNotEmpty()
}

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
 * Pure Kotlin parsers for ADB / Shizuku system properties, `dumpsys package`, HyperOS `Greezer`,
 * `MILLET_NO_RESTRICT_APP`, FCM `GcmService` / microG `McsService`, `cn.google.services`, and Bluetooth CDM.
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

        val user0Line = Regex("""(?m)^\s*User 0:.*$""").find(activeSection)?.value
        val targetUserScope = user0Line ?: activeSection

        val enabledState = Regex("""enabled=(\d+)""").find(targetUserScope)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val isInstalledForUser0 = !targetUserScope.contains("installed=false")
        val isHiddenForUser0 = targetUserScope.contains("hidden=true")

        if (!isSystem && !isInstalledForUser0) {
            return GmsPackageStatus(presence = GmsPresence.ABSENT)
        }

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

    /**
     * Parses package UID (`appId=10xxx` or `userId=10xxx`) from `dumpsys package <pkg>` for `cmd netpolicy`.
     */
    fun parsePackageUid(dumpsysOutput: String): Int? {
        val match = Regex("""(?:appId|userId)=(\d{4,6})""").find(dumpsysOutput)
        return match?.groupValues?.getOrNull(1)?.toIntOrNull()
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
     * Parses Xiaomi HyperOS `settings get system MILLET_NO_RESTRICT_APP` comma-separated allowlist.
     */
    fun parseMilletNoRestrictList(rawSetting: String): Set<String> {
        val trimmed = rawSetting.trim()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
            return emptySet()
        }
        return trimmed.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
            .toCollection(LinkedHashSet())
    }

    /**
     * Preserves all user-configured packages in `MILLET_NO_RESTRICT_APP` while appending missing [requiredPackages].
     */
    fun mergeMilletNoRestrictList(rawCurrent: String, requiredPackages: List<String>): String {
        val merged = LinkedHashSet(parseMilletNoRestrictList(rawCurrent))
        requiredPackages.forEach { pkg ->
            val clean = pkg.trim()
            if (clean.isNotEmpty()) merged.add(clean)
        }
        return merged.joinToString(",")
    }

    /**
     * Parses Xiaomi `dumpsys greezer` for `mGmsLimitEnabled` (`ImmobulusMode` GMS freeze controller).
     */
    fun parseGreezerGmsLimitEnabled(greezerDump: String): Boolean? {
        if (greezerDump.isBlank()) return null
        val match = Regex("""mGmsLimitEnabled\s*=\s*(true|false)""", RegexOption.IGNORE_CASE).find(greezerDump)
            ?: return null
        return match.groupValues[1].equals("true", ignoreCase = true)
    }

    /**
     * Parses live FCM / MCS socket state from `dumpsys activity service com.google.android.gms/.gcm.GcmService`
     * or `org.microg.gms/.gcm.McsService`.
     */
    fun parseFcmStatus(gcmServiceDump: String): FcmProbeStatus {
        if (gcmServiceDump.isBlank() || gcmServiceDump.contains("(nothing)", ignoreCase = true)) {
            return FcmProbeStatus(connected = false, endpointSummary = "FCM service inactive")
        }
        val hasErrFin = gcmServiceDump.contains("ERR_IO_FIN", ignoreCase = true)
        val connectedLine = gcmServiceDump.lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.contains(":5228") ||
                    line.contains(":443") ||
                    line.contains("Connected to", ignoreCase = true) ||
                    line.contains("status: CONNECTED", ignoreCase = true) ||
                    line.contains("Current connection:", ignoreCase = true)
            }

        val isConnected = (
            gcmServiceDump.contains("Connected", ignoreCase = true) &&
                !gcmServiceDump.contains("Not connected", ignoreCase = true) &&
                !gcmServiceDump.contains("Disconnected", ignoreCase = true)
            ) || (connectedLine != null && !connectedLine.contains("disconnected", ignoreCase = true))

        val summary = when {
            connectedLine != null -> connectedLine.take(90)
            isConnected -> "Connected (port 5228)"
            hasErrFin -> "Dropped by HyperOS freezer (ERR_IO_FIN)"
            else -> "Disconnected / Idle"
        }
        return FcmProbeStatus(
            connected = isConnected,
            endpointSummary = summary,
            hasErrIoFin = hasErrFin,
        )
    }

    /**
     * Extracts China-specific GMS restriction feature flags (`cn.google.services`, `SERVICES_RESTRICTED`).
     */
    fun parseCnGoogleRestrictionFeatures(pmFeaturesOutput: String): List<String> {
        if (pmFeaturesOutput.isBlank()) return emptyList()
        return pmFeaturesOutput.lineSequence()
            .map { it.removePrefix("feature:").trim() }
            .filter {
                it.equals("cn.google.services", ignoreCase = true) ||
                    it.contains("SERVICES_RESTRICTED", ignoreCase = true) ||
                    it.contains("cn.google", ignoreCase = true)
            }
            .distinct()
            .toList()
    }

    /**
     * Separates CN GMS overlays from `cmd overlay list` into mutable (`[x]`/`[ ]`) vs static (`---`).
     */
    fun parseCnOverlays(overlayListOutput: String): CnOverlayInspectResult {
        if (overlayListOutput.isBlank()) return CnOverlayInspectResult(emptyList(), emptyList())
        val mutable = mutableListOf<String>()
        val statics = mutableListOf<String>()

        overlayListOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.contains("GmsCn", ignoreCase = true) ||
                line.contains("cn.google", ignoreCase = true) ||
                line.contains("google.cn", ignoreCase = true)
            ) {
                val pkg = line.substringAfterLast(' ').trim()
                if (pkg.contains('.')) {
                    if (line.startsWith("---")) {
                        statics.add(pkg)
                    } else {
                        mutable.add(pkg)
                    }
                }
            }
        }
        return CnOverlayInspectResult(
            mutableOverlays = mutable.distinct(),
            staticOverlays = statics.distinct(),
        )
    }

    /**
     * Parses bonded Bluetooth devices (`MAC + Name`) from `dumpsys bluetooth_manager` for CompanionDevice association.
     */
    fun parseBondedBluetoothDevices(bluetoothDump: String): List<PairedBluetoothDevice> {
        if (bluetoothDump.isBlank()) return emptyList()
        val bondedSection = bluetoothDump.substringAfter("Bonded devices:", bluetoothDump)
            .substringBefore("\n\n")
        val regex = Regex("""([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\s*(?:\[[^\]]*]\s*)?[(-]?\s*([^\r\n)]*)""")
        val found = LinkedHashMap<String, PairedBluetoothDevice>()
        regex.findAll(bondedSection).forEach { m ->
            val mac = m.groupValues[1].uppercase()
            if (mac != "00:00:00:00:00:00" && !found.containsKey(mac)) {
                val rawName = m.groupValues[2].trim().trim('(', ')', '-', ' ')
                found[mac] = PairedBluetoothDevice(
                    macAddress = mac,
                    name = rawName.ifBlank { "Bluetooth Device ($mac)" },
                )
            }
        }
        return found.values.take(8).toList()
    }

    fun parseGrantedPermissions(
        dumpsysPackageOutput: String,
        expectedPermissions: List<String>,
    ): Pair<Int, List<String>> {
        if (dumpsysPackageOutput.isBlank() || expectedPermissions.isEmpty()) {
            return 0 to expectedPermissions
        }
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

    fun parseDualAppsConflict(
        pmListUsersOutput: String,
        dualUserPackagesOutput: String,
    ): Boolean {
        val hasDualUser = pmListUsersOutput.contains("UserInfo{999:") ||
            pmListUsersOutput.contains("XSpace", ignoreCase = true)
        if (!hasDualUser) return false
        return dualUserPackagesOutput.contains("com.google.android.projection.gearhead") ||
            dualUserPackagesOutput.contains("com.google.android.apps.maps") ||
            dualUserPackagesOutput.contains("com.google.android.gms")
    }
}
