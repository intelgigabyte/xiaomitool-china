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
     * `org.microg.gms` (`-user.apk`): coexists cleanly on unrooted Xiaomi/Redmi China ROMs where
     * `/product/priv-app/GmsCore` is already preloaded and signature-locked to Google's certificate.
     */
    USER_SIDE_BY_SIDE,

    /**
     * `com.google.android.gms` + `com.android.vending` (`-hw.apk`, includes `PlayGearheadService`):
     * installs directly on China ROMs that do NOT have a factory Google-signed `GmsCore` stub.
     */
    FULL_REPLACEMENT_HW,
}

data class MicrogReleaseAssetSet(
    val tagName: String,
    val userGmsUrl: String,
    val hwGmsUrl: String,
    val hwVendingUrl: String,
)

data class MicrogInstallResult(
    val flavor: MicrogInstallFlavor,
    val versionTag: String,
    val installedPackages: List<String>,
    val requiresInstallViaUsbToggle: Boolean = false,
)

/**
 * Fetches official `microg/GmsCore` Apache-2.0 releases from GitHub and installs the appropriate
 * non-root package set via Shizuku or Wireless ADB (`pm install-create -i com.android.vending`).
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

    suspend fun resolveLatestRelease(): MicrogReleaseAssetSet = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(GITHUB_LATEST_RELEASE_API)
                .header("Accept", "application/vnd.github+json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching FALLBACK_RELEASE
                val json = resp.body?.string().orEmpty()
                parseReleaseJson(json) ?: FALLBACK_RELEASE
            }
        }.getOrDefault(FALLBACK_RELEASE)
    }

    suspend fun downloadAndInstallMicrog(
        flavor: MicrogInstallFlavor,
        onStatus: (String) -> Unit = {},
    ): Result<MicrogInstallResult> = withContext(Dispatchers.IO) {
        runCatching {
            onStatus("Checking latest official microG release…")
            val release = resolveLatestRelease()
            val urlsToInstall = when (flavor) {
                MicrogInstallFlavor.USER_SIDE_BY_SIDE -> listOf("microG Services (user)" to release.userGmsUrl)
                MicrogInstallFlavor.FULL_REPLACEMENT_HW -> listOf(
                    "microG GmsCore (hw)" to release.hwGmsUrl,
                    "microG Companion / PlayGearheadService (hw)" to release.hwVendingUrl,
                )
            }

            val installedPkgs = mutableListOf<String>()
            for ((label, url) in urlsToInstall) {
                onStatus("Downloading $label (${release.tagName})…")
                val staged = apkInstaller.downloadAndStage(
                    url = url,
                    onProgress = { readBytes, totalBytes ->
                        val mb = readBytes / (1024 * 1024)
                        if (totalBytes > 0) {
                            val pct = (readBytes * 100 / totalBytes).coerceIn(0, 100)
                            onStatus("Downloading $label: $pct% (${mb}MB)")
                        } else {
                            onStatus("Downloading $label: ${mb}MB…")
                        }
                    },
                ).getOrThrow()

                onStatus("Installing $label via Shizuku / ADB…")
                val outcome = apkInstaller.installViaAdb(
                    apks = staged,
                    installerPackage = "com.android.vending",
                    onStatus = onStatus,
                ).getOrThrow()

                if (outcome.requiresInstallViaUsbToggle) {
                    return@runCatching MicrogInstallResult(
                        flavor = flavor,
                        versionTag = release.tagName,
                        installedPackages = installedPkgs,
                        requiresInstallViaUsbToggle = true,
                    )
                }
                installedPkgs.addAll(outcome.installedPackageNames)
            }

            MicrogInstallResult(
                flavor = flavor,
                versionTag = release.tagName,
                installedPackages = installedPkgs.distinct(),
                requiresInstallViaUsbToggle = false,
            )
        }
    }

    companion object {
        private const val GITHUB_LATEST_RELEASE_API = "https://api.github.com/repos/microg/GmsCore/releases/latest"

        val FALLBACK_RELEASE = MicrogReleaseAssetSet(
            tagName = "v0.3.19.252432",
            userGmsUrl = "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/org.microg.gms-252432038-user.apk",
            hwGmsUrl = "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/com.google.android.gms-252432038-hw.apk",
            hwVendingUrl = "https://github.com/microg/GmsCore/releases/download/v0.3.19.252432/com.android.vending-85222538-hw.apk",
        )

        /**
         * Pure-Kotlin parser for GitHub Releases JSON (JVM unit-test safe without Android `org.json` stubs).
         */
        fun parseReleaseJson(json: String): MicrogReleaseAssetSet? {
            if (json.isBlank()) return null
            val tag = Regex(""""tag_name"\s*:\s*"([^"]+)"""").find(json)?.groupValues?.getOrNull(1)
                ?: return null
            val urls = Regex(""""browser_download_url"\s*:\s*"(https://[^"]+\.apk)"""").findAll(json)
                .map { it.groupValues[1] }
                .toList()
            val userUrl = urls.firstOrNull { it.contains("org.microg.gms-") && it.endsWith("-user.apk") }
            val hwGmsUrl = urls.firstOrNull { it.contains("com.google.android.gms-") && it.endsWith("-hw.apk") }
            val hwVendUrl = urls.firstOrNull { it.contains("com.android.vending-") && it.endsWith("-hw.apk") }
            if (userUrl == null || hwGmsUrl == null || hwVendUrl == null) return null
            return MicrogReleaseAssetSet(
                tagName = tag,
                userGmsUrl = userUrl,
                hwGmsUrl = hwGmsUrl,
                hwVendingUrl = hwVendUrl,
            )
        }
    }
}
