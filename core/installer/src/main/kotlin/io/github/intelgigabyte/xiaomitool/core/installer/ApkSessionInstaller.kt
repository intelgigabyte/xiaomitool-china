package io.github.intelgigabyte.xiaomitool.core.installer

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.intelgigabyte.xiaomitool.core.adb.AdbSessionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

data class StagedApkInfo(
    val file: File,
    val displayName: String,
    val sizeBytes: Long,
    val fileSha256: String,
    val packageName: String?,
    val versionName: String?,
    val signerSha256: String?,
    val isKnownGoogleSigner: Boolean,
)

data class InstallOutcome(
    val installedPackageNames: List<String>,
    val sessionId: String,
    val rawOutput: String,
    val requiresInstallViaUsbToggle: Boolean = false,
)

/**
 * Real split-APK / single-APK / .apkm / .apks / .xapk staging, verification, download, and ADB installer.
 * Uses `pm install-create -i com.android.vending` -> `pm install-write` -> `pm install-commit`.
 */
@Singleton
class ApkSessionInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adbSession: AdbSessionRepository,
) {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun stageDir(): File = File(context.cacheDir, "installer_stage").apply { mkdirs() }

    fun hasBundledAsset(assetPath: String): Boolean {
        return runCatching {
            context.assets.open(assetPath).use { true }
        }.getOrDefault(false)
    }

    suspend fun stageFromBundledAsset(
        assetPath: String,
        onStatus: (String) -> Unit = {},
    ): Result<List<StagedApkInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = stageDir()
            dir.listFiles()?.forEach { it.deleteRecursively() }
            val fileName = assetPath.substringAfterLast('/').ifBlank { "bundled_payload.apk" }
            val outFile = File(dir, fileName)
            onStatus("Extracting bundled $fileName…")
            context.assets.open(assetPath).use { input ->
                FileOutputStream(outFile).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            listOf(inspectApkFile(outFile))
        }
    }

    suspend fun stageFromUris(uris: List<Uri>): Result<List<StagedApkInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            require(uris.isNotEmpty()) { "No APK files selected." }
            val dir = stageDir()
            dir.listFiles()?.forEach { it.deleteRecursively() }

            val extractedFiles = mutableListOf<File>()
            uris.forEachIndexed { idx, uri ->
                val name = resolveDisplayName(uri) ?: "package_$idx.apk"
                val lower = name.lowercase()
                if (lower.endsWith(".apkm") || lower.endsWith(".apks") || lower.endsWith(".xapk") || lower.endsWith(".zip")) {
                    context.contentResolver.openInputStream(uri)?.use { rawIn ->
                        ZipInputStream(rawIn).use { zis ->
                            var entry = zis.nextEntry
                            while (entry != null) {
                                if (!entry.isDirectory && entry.name.lowercase().endsWith(".apk")) {
                                    val safeName = entry.name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                                    val outFile = File(dir, safeName)
                                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                                    extractedFiles.add(outFile)
                                }
                                zis.closeEntry()
                                entry = zis.nextEntry
                            }
                        }
                    } ?: error("Cannot open selected archive: $name")
                } else {
                    val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val outFile = File(dir, if (safeName.endsWith(".apk", true)) safeName else "$safeName.apk")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(outFile).use { output -> input.copyTo(output) }
                    } ?: error("Cannot read selected file: $name")
                    extractedFiles.add(outFile)
                }
            }

            require(extractedFiles.isNotEmpty()) { "No .apk files found inside the selected file(s)." }
            extractedFiles.map { inspectApkFile(it) }
        }
    }

    suspend fun downloadAndStage(
        url: String,
        expectedSha256: String? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Result<List<StagedApkInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = url.trim()
            require(trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
                "URL must start with https:// or http://"
            }
            val dir = stageDir()
            dir.listFiles()?.forEach { it.deleteRecursively() }

            val request = Request.Builder().url(trimmed).build()
            val response = httpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                error("Download failed (HTTP ${response.code})")
            }
            val body = response.body ?: error("Empty response body")
            val total = body.contentLength()
            val rawName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "download.apk" }
            val dest = File(dir, rawName.replace(Regex("[^A-Za-z0-9._-]"), "_"))

            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(16 * 1024)
                    var readTotal = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (n > 0) {
                            output.write(buf, 0, n)
                            readTotal += n
                            onProgress(readTotal, total)
                        }
                    }
                }
            }

            if (!expectedSha256.isNullOrBlank()) {
                val actualHash = FileInputStream(dest).use { PackageVerifier.sha256Hex(it) }
                if (!PackageVerifier.matchesDigest(actualHash, expectedSha256)) {
                    dest.delete()
                    error("SHA-256 checksum mismatch! Actual=$actualHash")
                }
            }

            val lower = dest.name.lowercase()
            if (lower.endsWith(".apkm") || lower.endsWith(".apks") || lower.endsWith(".xapk") || lower.endsWith(".zip")) {
                val extracted = mutableListOf<File>()
                ZipInputStream(FileInputStream(dest)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && entry.name.lowercase().endsWith(".apk")) {
                            val safeName = entry.name.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                            val outFile = File(dir, safeName)
                            FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            extracted.add(outFile)
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                dest.delete()
                require(extracted.isNotEmpty()) { "Downloaded bundle contains no .apk files." }
                extracted.map { inspectApkFile(it) }
            } else {
                listOf(inspectApkFile(dest))
            }
        }
    }

    suspend fun installViaAdb(
        apks: List<StagedApkInfo>,
        installerPackage: String = "com.android.vending",
        onStatus: (String) -> Unit = {},
    ): Result<InstallOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            check(adbSession.isConnected) { "Wireless ADB is not connected. Connect in Step 3 first." }
            require(apks.isNotEmpty()) { "No staged APKs to install." }

            val remoteDir = "/data/local/tmp/xiaomitool_install"
            adbSession.runShell("rm -rf $remoteDir && mkdir -p $remoteDir")

            val remotePaths = mutableListOf<Pair<StagedApkInfo, String>>()
            apks.forEachIndexed { idx, info ->
                onStatus("Uploading ${info.displayName} (${idx + 1}/${apks.size})…")
                val remotePath = "$remoteDir/split_$idx.apk"
                FileInputStream(info.file).use { fis ->
                    adbSession.writeRemoteFile(fis, remotePath, info.sizeBytes).getOrThrow()
                }
                remotePaths.add(info to remotePath)
            }

            onStatus("Creating package install session (installer=$installerPackage)…")
            val createCmdPrimary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                "pm install-create -r -d --bypass-low-target-sdk-block -i $installerPackage"
            } else {
                "pm install-create -r -d -i $installerPackage"
            }
            var createRes = adbSession.runShell(createCmdPrimary).getOrThrow()
            var sessionId = parseSessionId(createRes.stdout)
            if (sessionId == null) {
                createRes = adbSession.runShell("pm install-create -r -d -i $installerPackage").getOrThrow()
                sessionId = parseSessionId(createRes.stdout)
            }
            if (sessionId == null) {
                val restricted = createRes.stdout.contains("USER_RESTRICTED", ignoreCase = true) ||
                    createRes.isXiaomiSecuritySettingsBlocked
                adbSession.runShell("rm -rf $remoteDir")
                if (restricted) {
                    return@runCatching InstallOutcome(
                        installedPackageNames = emptyList(),
                        sessionId = "",
                        rawOutput = createRes.stdout,
                        requiresInstallViaUsbToggle = true,
                    )
                }
                error("pm install-create failed: ${createRes.stdout}")
            }

            try {
                remotePaths.forEachIndexed { idx, (info, remotePath) ->
                    onStatus("Writing ${info.displayName} to session $sessionId…")
                    val writeRes = adbSession.runShell(
                        "pm install-write -S ${info.sizeBytes} $sessionId split_$idx.apk $remotePath",
                        timeoutMs = 60_000L,
                    ).getOrThrow()
                    if (!writeRes.isSuccess) {
                        error("pm install-write failed for ${info.displayName}: ${writeRes.stdout}")
                    }
                }

                onStatus("Committing install session $sessionId…")
                val commitRes = adbSession.runShell(
                    "pm install-commit $sessionId",
                    timeoutMs = 90_000L,
                ).getOrThrow()
                val raw = commitRes.stdout
                val restricted = raw.contains("INSTALL_FAILED_USER_RESTRICTED", ignoreCase = true) ||
                    raw.contains("canceled by user", ignoreCase = true)
                if (!commitRes.isSuccess || !raw.contains("Success", ignoreCase = true)) {
                    if (restricted) {
                        return@runCatching InstallOutcome(
                            installedPackageNames = emptyList(),
                            sessionId = sessionId,
                            rawOutput = raw,
                            requiresInstallViaUsbToggle = true,
                        )
                    }
                    error("pm install-commit failed: $raw")
                }

                InstallOutcome(
                    installedPackageNames = apks.mapNotNull { it.packageName }.distinct(),
                    sessionId = sessionId,
                    rawOutput = raw,
                    requiresInstallViaUsbToggle = false,
                )
            } catch (t: Throwable) {
                runCatching { adbSession.runShell("pm install-abandon $sessionId") }
                throw t
            } finally {
                runCatching { adbSession.runShell("rm -rf $remoteDir") }
            }
        }
    }

    private fun inspectApkFile(file: File): StagedApkInfo {
        val fileHash = FileInputStream(file).use { PackageVerifier.sha256Hex(it) }
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val pkgInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(file.absolutePath, flags)
            }
        }.getOrNull()

        val signerSha256 = pkgInfo?.signingInfo?.apkContentsSigners?.firstOrNull()?.let { sig ->
            MessageDigest.getInstance("SHA-256")
                .digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }

        val isKnownGoogle = signerSha256 != null &&
            KNOWN_GOOGLE_CERT_SHA256.any { PackageVerifier.matchesDigest(signerSha256, it) }

        return StagedApkInfo(
            file = file,
            displayName = file.name,
            sizeBytes = file.length(),
            fileSha256 = fileHash,
            packageName = pkgInfo?.packageName,
            versionName = pkgInfo?.versionName,
            signerSha256 = signerSha256,
            isKnownGoogleSigner = isKnownGoogle,
        )
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        // Official Google signing certificate SHA-256 digests (GMS / Maps / Play / Android Auto)
        val KNOWN_GOOGLE_CERT_SHA256 = setOf(
            "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf", // Android Auto (CN=gearhead, Google Inc.)
            "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83", // Google Play Services / Maps
            "7ce83c1b71f3d572fed04c8d40c5cb10ff75e6d87d9df2fbd53f0468c2905053", // Android Auto (alternate)
            "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a", // Google Platform / GSF
        )

        fun parseSessionId(stdout: String): String? =
            Regex("""\[(\d+)]""").find(stdout)?.groupValues?.getOrNull(1)
    }
}
