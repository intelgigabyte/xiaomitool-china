package io.github.intelgigabyte.xiaomitool.core.installer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class MicrogInstallFlavor {
    /**
     * `app.revanced.android.gms` (`-hw-signed.apk`, Xiaomi/Huawei-compatible Apache-2.0 microG build,
     * same package lineage as `Chokage/MicroG-Xiaomi` & `ReVanced/GmsCore`):
     * Bundled offline inside `assets/payloads/microg-xiaomi-gmscore.apk` so it installs in 1 tap
     * with ZERO `INSTALL_FAILED_UID_CHANGED` or Google certificate conflict on Xiaomi China ROMs!
     */
    XIAOMI_BUNDLED_SIDE_BY_SIDE,

    /**
     * `org.microg.gms` (`-user.apk` from `microg/GmsCore`): online side-by-side alternative.
     */
    UPSTREAM_USER_ONLINE,
}

data class MicrogReleaseAssetSet(
    val tagName: String,
    val xiaomiHwGmsUrl: String,
    val userGmsUrl: String,
)

data class MicrogInstallResult(
    val flavor: MicrogInstallFlavor,
    val versionTag: String,
    val installedPackages: List<String>,
    val installedFromBundledAsset: Boolean,
    val requiresInstallViaUsbToggle: Boolean = false,
)

/**
 * Installs Xiaomi-compatible microG Services (`app.revanced.android.gms`) and clean-room embedded
 * helper APKs (`xiaomitool-aa-role-overlay.apk`, `xiaomitool-tts-stub.apk`, `xiaomitool-velvet-stub.apk`)
 * directly from bundled APK assets (offline-first!) or official GitHub Releases via Shizuku / Wireless ADB.
 */
@Singleton
class MicrogReleaseInstaller @Inject constructor(
    private val apkInstaller: ApkSessionInstaller,
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun isXiaomiMicrogBundledOffline(): Boolean =
        apkInstaller.hasBundledAsset(ASSET_MICROG_XIAOMI)

    fun isAutomotiveOverlayBundled(): Boolean =
        apkInstaller.hasBundledAsset(ASSET_AA_ROLE_OVERLAY)

    /**
     * Installs Xiaomi-compatible microG (`app.revanced.android.gms`), preferring the verified
     * offline payload bundled inside `assets/payloads/microg-xiaomi-gmscore.apk`.
     */
    suspend fun installXiaomiMicrog(
        preferBundledOffline: Boolean = true,
        onStatus: (String) -> Unit = {},
    ): Result<MicrogInstallResult> = withContext(Dispatchers.IO) {
        runCatching {
            if (preferBundledOffline && apkInstaller.hasBundledAsset(ASSET_MICROG_XIAOMI)) {
                val staged = apkInstaller.stageFromBundledAsset(ASSET_MICROG_XIAOMI, onStatus).getOrThrow()
                val version = staged.firstOrNull()?.versionName ?: BUNDLED_MICROG_VERSION
                onStatus("Installing bundled Xiaomi microG ($version) via Shizuku / ADB…")
                val outcome = apkInstaller.installViaAdb(
                    apks = staged,
                    installerPackage = "com.android.vending",
                    onStatus = onStatus,
                ).getOrThrow()

                return@runCatching MicrogInstallResult(
                    flavor = MicrogInstallFlavor.XIAOMI_BUNDLED_SIDE_BY_SIDE,
                    versionTag = version,
                    installedPackages = outcome.installedPackageNames.ifEmpty { listOf(XIAOMI_MICROG_PKG) },
                    installedFromBundledAsset = true,
                    requiresInstallViaUsbToggle = outcome.requiresInstallViaUsbToggle,
                )
            }

            // Online fallback if running from a stripped debug build without bundled assets
            onStatus("Fetching latest Xiaomi-compatible microG release…")
            val release = resolveLatestXiaomiRelease()
            val staged = apkInstaller.downloadAndStage(
                url = release.xiaomiHwGmsUrl,
                onProgress = { readBytes, totalBytes ->
                    val mb = readBytes / (1024 * 1024)
                    if (totalBytes > 0) {
                        val pct = (readBytes * 100 / totalBytes).coerceIn(0, 100)
                        onStatus("Downloading Xiaomi microG: $pct% (${mb}MB)")
                    } else {
                        onStatus("Downloading Xiaomi microG: ${mb}MB…")
                    }
                },
            ).getOrThrow()

            onStatus("Installing Xiaomi microG (${release.tagName}) via Shizuku / ADB…")
            val outcome = apkInstaller.installViaAdb(
                apks = staged,
                installerPackage = "com.android.vending",
                onStatus = onStatus,
            ).getOrThrow()

            MicrogInstallResult(
                flavor = MicrogInstallFlavor.XIAOMI_BUNDLED_SIDE_BY_SIDE,
                versionTag = release.tagName,
                installedPackages = outcome.installedPackageNames.ifEmpty { listOf(XIAOMI_MICROG_PKG) },
                installedFromBundledAsset = false,
                requiresInstallViaUsbToggle = outcome.requiresInstallViaUsbToggle,
            )
        }
    }

    /**
     * Installs one of our clean-room compiled helper APKs (`xiaomitool-aa-role-overlay.apk`,
     * `xiaomitool-tts-stub.apk`, or `xiaomitool-velvet-stub.apk`) from bundled `assets/payloads/`.
     */
    suspend fun installBundledHelperApk(
        assetPath: String,
        onStatus: (String) -> Unit = {},
    ): Result<InstallOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            check(apkInstaller.hasBundledAsset(assetPath)) {
                "Bundled payload not found in APK assets: $assetPath"
            }
            val staged = apkInstaller.stageFromBundledAsset(assetPath, onStatus).getOrThrow()
            apkInstaller.installViaAdb(
                apks = staged,
                installerPackage = "com.android.vending",
                onStatus = onStatus,
            ).getOrThrow()
        }
    }

    suspend fun resolveLatestXiaomiRelease(): MicrogReleaseAssetSet = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(REVANCED_GMSCORE_LATEST_API)
                .header("Accept", "application/vnd.github+json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching FALLBACK_RELEASE
                val json = resp.body?.string().orEmpty()
                parseReleaseJson(json) ?: FALLBACK_RELEASE
            }
        }.getOrDefault(FALLBACK_RELEASE)
    }

    companion object {
        const val XIAOMI_MICROG_PKG = "app.revanced.android.gms"
        const val BUNDLED_MICROG_VERSION = "0.3.13.2.250932-hw"

        const val ASSET_MICROG_XIAOMI = "payloads/microg-xiaomi-gmscore.apk"
        const val ASSET_AA_ROLE_OVERLAY = "payloads/xiaomitool-aa-role-overlay.apk"
        const val ASSET_TTS_STUB = "payloads/xiaomitool-tts-stub.apk"
        const val ASSET_VELVET_STUB = "payloads/xiaomitool-velvet-stub.apk"

        private const val REVANCED_GMSCORE_LATEST_API = "https://api.github.com/repos/ReVanced/GmsCore/releases/latest"

        val FALLBACK_RELEASE = MicrogReleaseAssetSet(
            tagName = "v0.3.13.2.250932",
            xiaomiHwGmsUrl = "https://github.com/ReVanced/GmsCore/releases/download/v0.3.13.2.250932/app.revanced.android.gms-250932004-hw-signed.apk",
            userGmsUrl = "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/org.microg.gms-252432038-user.apk",
        )

        fun parseReleaseJson(json: String): MicrogReleaseAssetSet? {
            if (json.isBlank()) return null
            val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.getOrNull(1)
                ?: return null
            val urls = Regex(""""browser_download_url"\s*:\s*"(https://[^"]+\.apk)"""").findAll(json)
                .map { it.groupValues[1] }
                .toList()
            val hwUrl = urls.firstOrNull { it.contains("app.revanced.android.gms-") && it.contains("-hw") }
                ?: urls.firstOrNull { it.contains("app.revanced.android.gms-") }
                ?: return null
            return MicrogReleaseAssetSet(
                tagName = tag,
                xiaomiHwGmsUrl = hwUrl,
                userGmsUrl = FALLBACK_RELEASE.userGmsUrl,
            )
        }
    }
}
