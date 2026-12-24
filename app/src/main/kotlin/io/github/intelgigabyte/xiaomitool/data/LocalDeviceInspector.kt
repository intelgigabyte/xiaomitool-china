package io.github.intelgigabyte.xiaomitool.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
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
    val androidRelease: String,
    val apiLevel: Int,
    val securityPatch: String,
    val primaryAbi: String,
    val fingerprint: String,
    val isWifiConnected: Boolean,
    val isGpsEnabled: Boolean,
    val gmsProbe: LocalPackageProbe,
    val gsfProbe: LocalPackageProbe,
    val playStoreProbe: LocalPackageProbe,
    val androidAutoProbe: LocalPackageProbe,
)

@Singleton
class LocalDeviceInspector @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun capture(): LocalDeviceSnapshot {
        return LocalDeviceSnapshot(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE,
            apiLevel = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown",
            fingerprint = Build.FINGERPRINT,
            isWifiConnected = checkWifiConnected(),
            isGpsEnabled = checkGpsEnabled(),
            gmsProbe = probePackage("com.google.android.gms"),
            gsfProbe = probePackage("com.google.android.gsf"),
            playStoreProbe = probePackage("com.android.vending"),
            androidAutoProbe = probePackage("com.google.android.projection.gearhead"),
        )
    }

    private fun probePackage(packageName: String): LocalPackageProbe {
        return runCatching {
            val pm = context.packageManager
            val flags = PackageManager.MATCH_DISABLED_COMPONENTS
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, flags)
            }
            val appInfo = pkgInfo.applicationInfo
            val isSystem = appInfo != null && (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            LocalPackageProbe(
                packageName = packageName,
                installed = true,
                enabled = appInfo?.enabled ?: false,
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
