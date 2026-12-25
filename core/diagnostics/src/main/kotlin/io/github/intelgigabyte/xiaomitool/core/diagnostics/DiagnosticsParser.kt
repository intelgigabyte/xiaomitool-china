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
    val installerPackageName: String? = null,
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
    val customAutomotiveOverlayActive: Boolean = false,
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

    const val CUSTOM_AA_OVERLAY_PKG = "com.manhdung.xiaomitool.overlay.automotive"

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
     * Parses `dumpsys package <pkg>` specifically targeting **`User 0:`**, while checking both
     * active `/data/app` and `Hidden system packages:` (`codePath=/product/priv-app/...`) so
     * Play-Store-updated privileged GMS packages on HyperOS 2/3 Android 15–17 are never misclassified.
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

        val installerMatch = Regex("""installerPackageName=([^\s]+)""").find(activeSection)
        val installerPkg = installerMatch?.groupValues?.getOrNull(1)?.takeIf { !it.equals("null", ignoreCase = true) }

        val pkgFlagsLine = Regex("""pkgFlags=\[\s*([^\]]+)\s*]""").find(activeSection)
            ?.groupValues?.getOrNull(1)
            ?: Regex("""flags=\[\s*([^\]]+)\s*]""").find(activeSection)?.groupValues?.getOrNull(1)
            ?: ""
        val privateFlagsLine = Regex("""privateFlags=\[\s*([^\]]+)\s*]""").find(activeSection)
            ?.groupValues?.getOrNull(1)
            ?: ""

        // Check full dumpsysOutput for /priv-app/ so updated system apps (UPDATED_SYSTEM_APP in /data/app
        // backed by a factory /product/priv-app stub) retain isSystem=true and isPrivileged=true!
        val hasPrivAppCodePath = dumpsysOutput.contains("/priv-app/", ignoreCase = true)
        val hasSystemCodePath = hasPrivAppCodePath ||
            dumpsysOutput.contains("codePath=/system/", ignoreCase = true) ||
            dumpsysOutput.contains("codePath=/product/", ignoreCase = true) ||
            dumpsysOutput.contains("codePath=/system_ext/", ignoreCase = true)

        val isSystem = pkgFlagsLine.contains("SYSTEM") ||
            pkgFlagsLine.contains("UPDATED_SYSTEM_APP") ||
            hasSystemCodePath
        val isPrivileged = pkgFlagsLine.contains("PRIVILEGED") ||
            privateFlagsLine.contains("PRIVILEGED") ||
            hasPrivAppCodePath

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
            installerPackageName = installerPkg,
        )
    }

    /**
     * Extracts all on-device `.apk` paths (`base.apk` + `split_*.apk`) from `pm path <pkg>`.
     */
    fun parsePmPaths(pmPathOutput: String): List<String> {
        if (pmPathOutput.isBlank()) return emptyList()
        return pmPathOutput.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") && it.endsWith(".apk") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.startsWith("/") && !it.contains("'") && !it.contains("\"") }
            .toList()
    }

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

    fun mergeMilletNoRestrictList(rawCurrent: String, requiredPackages: List<String>): String {
        val merged = LinkedHashSet(parseMilletNoRestrictList(rawCurrent))
        requiredPackages.forEach { pkg ->
            val clean = pkg.trim()
            if (clean.isNotEmpty()) merged.add(clean)
        }
        return merged.joinToString(",")
    }

    fun parseGreezerGmsLimitEnabled(greezerDump: String): Boolean? {
        if (greezerDump.isBlank()) return null
        val match = Regex("""mGmsLimitEnabled\s*=\s*(true|false)""", RegexOption.IGNORE_CASE).find(greezerDump)
            ?: return null
        return match.groupValues[1].equals("true", ignoreCase = true)
    }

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

    fun parseCnOverlays(overlayListOutput: String): CnOverlayInspectResult {
        if (overlayListOutput.isBlank()) return CnOverlayInspectResult(emptyList(), emptyList(), false)
        val mutable = mutableListOf<String>()
        val statics = mutableListOf<String>()
        var customActive = false

        overlayListOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.contains(CUSTOM_AA_OVERLAY_PKG, ignoreCase = true) && line.startsWith("[x]")) {
                customActive = true
            }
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
            customAutomotiveOverlayActive = customActive,
        )
    }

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

    /**
     * Checks `cmd package query-activities --brief -a android.hardware.usb.action.USB_ACCESSORY_ATTACHED`
     * to verify that `FirstActivityImpl` (which ships `android:enabled="false"` in `gearhead` manifest
     * and stays disabled on Xiaomi China ROMs, causing "No installed apps work with this USB accessory")
     * is enabled and actively handling USB AOA attachments.
     */
    fun parseUsbAccessoryHandlerActive(queryActivitiesOutput: String): Boolean {
        if (queryActivitiesOutput.isBlank() ||
            queryActivitiesOutput.contains("No activities found", ignoreCase = true)
        ) {
            return false
        }
        return queryActivitiesOutput.contains("com.google.android.projection.gearhead/", ignoreCase = true) ||
            queryActivitiesOutput.contains("com.google.android.gms/", ignoreCase = true)
    }

    /**
     * Detects whether Android Auto's Developer Head Unit Server (`ServerSocket(5277)`) is currently
     * listening, supporting both `netstat -tln` (`:5277`) and `/proc/net/tcp` + `/proc/net/tcp6`
     * (`:149D` in hex with socket state `0A` = `TCP_LISTEN`).
     */
    fun parseHeadUnitServerListening(socketOutput: String): Boolean {
        if (socketOutput.isBlank()) return false
        return socketOutput.lineSequence().any { raw ->
            val line = raw.trim()
            val netstatMatch = line.contains(":5277 ") || line.endsWith(":5277")
            val procTcpMatch = Regex("""^[0-9]+:\s+[0-9A-Fa-f]+:149[Dd]\s+[0-9A-Fa-f]+:[0-9A-Fa-f]+\s+0[Aa]\b""")
                .containsMatchIn(line)
            netstatMatch || procTcpMatch
        }
    }

    /**
     * Extracts projection/USB/wireless/car components inside `dumpsys package <pkg>` that are either
     * listed under User 0 `disabledComponents:` or match critical entry-point names (`FirstActivity`,
     * `CarUsbReceiver`, `CarBluetoothReceiver`, `WirelessStartup`, `VnLaunchPadActivity`) so `uid=2000`
     * can enable them via `pm enable --user 0`.
     */
    fun discoverProjectionComponentsToEnable(
        dumpsysPackageOutput: String,
        targetPkg: String,
    ): List<String> {
        if (dumpsysPackageOutput.isBlank()) return emptyList()
        val found = LinkedHashSet<String>()
        val user0Scope = dumpsysPackageOutput.substringBefore("User 999:")

        // 1. Any explicit component under disabledComponents:
        val disabledBlock = user0Scope.substringAfter("disabledComponents:", "")
            .substringBefore("enabledComponents:")
            .substringBefore("runtime permissions:")
        Regex("""^\s+([A-Za-z0-9._$]+)\s*$""", RegexOption.MULTILINE)
            .findAll(disabledBlock)
            .forEach { m ->
                val cls = m.groupValues[1].trim()
                if (cls.contains('.')) {
                    found.add("$targetPkg/$cls")
                }
            }

        // 2. Any declared component in `targetPkg` matching USB AOA / Duplex / Wireless / Car receivers
        val componentRegex = Regex("""$targetPkg/([A-Za-z0-9._$]+)""")
        val keywords = listOf(
            "FirstActivity",
            "CarUsbReceiver",
            "CarBluetoothReceiver",
            "WirelessStartup",
            "VnLaunchPadActivity",
            "UsbAccessory",
            "FlagOverrideReceiver",
        )
        componentRegex.findAll(user0Scope).forEach { m ->
            val cls = m.groupValues[1].trimEnd(':', ',', ';', ')')
            val fullClass = if (cls.startsWith(".")) "$targetPkg$cls" else cls
            if (keywords.any { kw -> fullClass.contains(kw, ignoreCase = true) }) {
                found.add("$targetPkg/$fullClass")
            }
        }
        return found.toList()
    }
}
