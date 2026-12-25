package io.github.intelgigabyte.xiaomitool.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.intelgigabyte.xiaomitool.core.diagnostics.DiagnosticsParser
import io.github.intelgigabyte.xiaomitool.core.diagnostics.RomVariant
import io.github.intelgigabyte.xiaomitool.core.diagnostics.SystemPropReader
import javax.inject.Inject
import javax.inject.Singleton

data class LocalPackageProbe(
    val packageName: String,
    val installed: Boolean,
    val enabled: Boolean,
    val isSystemApp: Boolean,
    val versionName: String?,
)

data class LocalDeviceSnapshot(
    val manufacturer: String,
    val model: String,
    val osVersionLabel: String,
    val romVariant: RomVariant,
    val androidRelease: String,
    val apiLevel: Int,
    val securityPatch: String,
    val primaryAbi: String,
    val fingerprint: String,
    val isWifiConnected: Boolean,
    val isGpsEnabled: Boolean,
    val locationProviders: List<String>,
    val devOptionsEnabled: Boolean,
    val usbDebuggingEnabled: Boolean,
    val wirelessDebuggingEnabled: Boolean,
    val gmsProbe: LocalPackageProbe,
    val gsfProbe: LocalPackageProbe,
    val playStoreProbe: LocalPackageProbe,
    val xiaomiMicrogProbe: LocalPackageProbe,
    val androidAutoProbe: LocalPackageProbe,
) {
    fun toPlainSummary(): String = buildString {
        appendLine("=== XiaomiTool China Local Device Telemetry ===")
        appendLine("Device           : $manufacturer $model")
        appendLine("OS / ROM         : $osVersionLabel ($romVariant)")
        appendLine("Android          : $androidRelease (API $apiLevel, patch $securityPatch)")
        appendLine("ABI              : $primaryAbi")
        appendLine("Fingerprint      : $fingerprint")
        appendLine("Wi-Fi / GPS      : wifi=$isWifiConnected, gps=$isGpsEnabled, providers=$locationProviders")
        appendLine("Dev / USB / WiFi : dev=$devOptionsEnabled, usbDebug=$usbDebuggingEnabled, wifiDebug=$wirelessDebuggingEnabled")
        appendLine("GMS              : installed=${gmsProbe.installed}, enabled=${gmsProbe.enabled}, sys=${gmsProbe.isSystemApp}, v=${gmsProbe.versionName}")
        appendLine("GSF              : installed=${gsfProbe.installed}, enabled=${gsfProbe.enabled}, sys=${gsfProbe.isSystemApp}, v=${gsfProbe.versionName}")
        appendLine("Play Store       : installed=${playStoreProbe.installed}, enabled=${playStoreProbe.enabled}, v=${playStoreProbe.versionName}")
        appendLine("Xiaomi microG    : installed=${xiaomiMicrogProbe.installed}, enabled=${xiaomiMicrogProbe.enabled}, v=${xiaomiMicrogProbe.versionName}")
        appendLine("Android Auto     : installed=${androidAutoProbe.installed}, enabled=${androidAutoProbe.enabled}, sys=${androidAutoProbe.isSystemApp}, v=${androidAutoProbe.versionName}")
    }
}

@Singleton
class LocalDeviceInspector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun capture(): LocalDeviceSnapshot {
        val osLabel = SystemPropReader.readXiaomiOsVersion()
        val region = SystemPropReader.get("ro.miui.region")
        val modDev = SystemPropReader.get("ro.product.mod_device")
        val inc = SystemPropReader.get("ro.build.version.incremental", Build.VERSION.INCREMENTAL)
        val romVariant = DiagnosticsParser.detectRomVariant(region, modDev, inc)

        val devEnabled = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
        val usbDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)
        val wifiDebug = runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)

        val providers = runCatching {
            val lm = context.getSystemService(LocationManager::class.java)
            lm?.getProviders(true)?.sorted().orEmpty()
        }.getOrDefault(emptyList())

        return LocalDeviceSnapshot(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            osVersionLabel = osLabel.ifBlank { "Android ${Build.VERSION.RELEASE}" },
            romVariant = romVariant,
            androidRelease = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            fingerprint = Build.FINGERPRINT,
            isWifiConnected = checkWifiConnected(),
            isGpsEnabled = checkGpsEnabled(),
            locationProviders = providers,
            devOptionsEnabled = devEnabled,
            usbDebuggingEnabled = usbDebug,
            wirelessDebuggingEnabled = wifiDebug,
            gmsProbe = probePackage("com.google.android.gms"),
            gsfProbe = probePackage("com.google.android.gsf"),
            playStoreProbe = probePackage("com.android.vending"),
            xiaomiMicrogProbe = probePackage("app.revanced.android.gms"),
            androidAutoProbe = probePackage("com.google.android.projection.gearhead"),
        )
    }

    private fun probePackage(packageName: String): LocalPackageProbe {
        return runCatching {
            val pm = context.packageManager
            // Include MATCH_UNINSTALLED_PACKAGES + MATCH_DISABLED_COMPONENTS to detect dormant CN ROM GMS stubs,
            // and verify FLAG_INSTALLED so an uninstalled-for-user-0 stub is accurately shown as Disabled/Dormant.
            val flags = PackageManager.MATCH_DISABLED_COMPONENTS or PackageManager.MATCH_UNINSTALLED_PACKAGES
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
            val appInfo = pkgInfo.applicationInfo
            val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val isInstalledForUser0 = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_INSTALLED) != 0
            val isEffectivelyEnabled = isInstalledForUser0 && (appInfo?.enabled == true)
            LocalPackageProbe(
                packageName = packageName,
                installed = true,
                enabled = isEffectivelyEnabled,
                isSystemApp = isSystem,
                versionName = pkgInfo.versionName,
            )
        }.getOrElse {
            LocalPackageProbe(
                packageName = packageName,
                installed = false,
                enabled = false,
                isSystemApp = false,
                versionName = null,
            )
        }
    }

    private fun checkWifiConnected(): Boolean {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    private fun checkGpsEnabled(): Boolean {
        return runCatching {
            val lm = context.getSystemService(LocationManager::class.java) ?: return false
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
    }
}
