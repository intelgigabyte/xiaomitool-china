package io.github.intelgigabyte.xiaomitool.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsParserTest {

    @Test
    fun detectsChinaHyperOsRom() {
        val variant = DiagnosticsParser.detectRomVariant(
            regionProp = "CN",
            modDeviceProp = "houji",
            incrementalVersion = "OS2.0.10.0.VNCCNXM",
        )
        assertEquals(RomVariant.CHINA, variant)
    }

    @Test
    fun detectsGlobalRom() {
        val variant = DiagnosticsParser.detectRomVariant(
            regionProp = "VN",
            modDeviceProp = "houji_global",
            incrementalVersion = "OS2.0.5.0.VNCMIXM",
        )
        assertEquals(RomVariant.GLOBAL, variant)
    }

    @Test
    fun parsesDisabledPrivilegedGmsAsStrategyA() {
        val sampleDumpsys = """
            Packages:
              Package [com.google.android.gms] (abcd123):
                versionName=24.36.33 (190400-677474636)
                pkgFlags=[ SYSTEM HAS_CODE ALLOW_CLEAR_USER_DATA PERSISTENT ]
                privateFlags=[ PRIVILEGED PRIVATE_FROM_OEM ]
                User 0: ceDataInode=1234 installed=true hidden=false enabled=2
        """.trimIndent()

        val status = DiagnosticsParser.parseGmsDumpsys(sampleDumpsys)
        assertEquals(GmsPresence.PRIVILEGED_DISABLED_OR_HIDDEN, status.presence)
        assertEquals("24.36.33", status.versionName)
        assertTrue(status.isSystem)
        assertTrue(status.isPrivileged)
        assertFalse(status.isEnabled)
        assertEquals(RecommendedStrategy.STRATEGY_A_NATIVE_GMS, DiagnosticsParser.recommendStrategy(status))
    }

    @Test
    fun parsesMissingGmsAsStrategyB() {
        val status = DiagnosticsParser.parseGmsDumpsys("Unable to find package: com.google.android.gms")
        assertEquals(GmsPresence.ABSENT, status.presence)
        assertEquals(RecommendedStrategy.STRATEGY_B_MICROG_EXPERIMENTAL, DiagnosticsParser.recommendStrategy(status))
    }
}
