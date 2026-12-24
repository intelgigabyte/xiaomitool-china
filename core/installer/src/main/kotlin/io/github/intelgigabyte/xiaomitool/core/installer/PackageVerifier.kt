package io.github.intelgigabyte.xiaomitool.core.installer

import java.io.InputStream
import java.security.MessageDigest

/**
 * Metadata describing an externally hosted APK / split-APK package to download and verify at runtime.
 * Proprietary Google APKs are NEVER bundled in the repository or inside the app APK.
 */
data class RemotePackageSpec(
    val packageName: String,
    val versionName: String,
    val downloadUrls: List<String>,
    val expectedFileSha256: String,
    val expectedSignerCertSha256: String,
    val isSplitApk: Boolean = false,
)

/**
 * Cryptographic hash & certificate digest verification helpers for downloaded packages.
 */
object PackageVerifier {
    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8 * 1024)
        var read = input.read(buffer)
        while (read >= 0) {
            if (read > 0) {
                digest.update(buffer, 0, read)
            }
            read = input.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun normalizeDigest(digest: String): String =
        digest.replace(":", "").replace(" ", "").trim().lowercase()

    fun matchesDigest(actual: String, expected: String): Boolean {
        val a = normalizeDigest(actual)
        val e = normalizeDigest(expected)
        return a.length == 64 && a == e
    }
}
