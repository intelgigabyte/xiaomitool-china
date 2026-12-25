package io.github.intelgigabyte.xiaomitool.core.installer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class PackageVerifierTest {
    @Test
    fun computesKnownSha256Hex() {
        val actual = PackageVerifier.sha256Hex(ByteArrayInputStream("xiaomitool".toByteArray()))
        assertEquals(64, actual.length)
        assertTrue(PackageVerifier.matchesDigest(actual, actual.uppercase()))
    }

    @Test
    fun normalizesColonSeparatedCertDigests() {
        val hex = "895ba466773fa0f0f117c65994b768b7674ea62b46b26cf376947d3ef5e431bc"
        val colon = "89:5B:A4:66:77:3F:A0:F0:F1:17:C6:59:94:B7:68:B7:67:4E:A6:2B:46:B2:6C:F3:76:94:7D:3E:F5:E4:31:BC"
        assertTrue(PackageVerifier.matchesDigest(hex, colon))
        assertFalse(PackageVerifier.matchesDigest("short", colon))
    }

    @Test
    fun parsesPmInstallCreateSessionId() {
        assertEquals("987654321", ApkSessionInstaller.parseSessionId("Success: created install session [987654321]"))
        assertEquals(null, ApkSessionInstaller.parseSessionId("Failure [INSTALL_FAILED_USER_RESTRICTED]"))
    }

    @Test
    fun parsesXiaomiMicrogGithubReleaseAssetsJson() {
        val sampleJson = """
            {
              "tag_name": "v0.3.13.2.250932",
              "assets": [
                {"browser_download_url": "https://github.com/ReVanced/GmsCore/releases/download/v0.3.13.2.250932/app.revanced.android.gms-250932004-hw-signed.apk"},
                {"browser_download_url": "https://github.com/ReVanced/GmsCore/releases/download/v0.3.13.2.250932/app.revanced.android.gms-250932004-signed.apk"}
              ]
            }
        """.trimIndent()

        val parsed = MicrogReleaseInstaller.parseReleaseJson(sampleJson)
        assertNotNull(parsed)
        assertEquals("v0.3.13.2.250932", parsed!!.tagName)
        assertTrue(parsed.xiaomiHwGmsUrl.contains("-hw-signed.apk"))
    }
}
