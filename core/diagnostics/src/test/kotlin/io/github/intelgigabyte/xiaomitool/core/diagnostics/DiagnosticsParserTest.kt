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
    fun ignoresXiaomiDualAppsUser999UninstalledStateWhenUser0IsEnabled() {
        val dualAppsDumpsys = """
            Packages:
              Package [com.google.android.gms] (abcd123):
                versionName=25.04.34
                pkgFlags=[ SYSTEM HAS_CODE PERSISTENT ]
                privateFlags=[ PRIVILEGED PRIVATE_FROM_OEM ]
                User 0: ceDataInode=40192 installed=true hidden=false suspended=false enabled=1
                User 999: ceDataInode=0 installed=false hidden=true suspended=false enabled=3
        """.trimIndent()

        val status = DiagnosticsParser.parseGmsDumpsys(dualAppsDumpsys)
        assertEquals(GmsPresence.PRIVILEGED_ENABLED, status.presence)
        assertTrue(status.isPrivileged)
        assertTrue(status.isEnabled)
    }

    @Test
    fun parsesMissingGmsAsStrategyB() {
        val status = DiagnosticsParser.parseGmsDumpsys("Unable to find package: com.google.android.gms")
        assertEquals(GmsPresence.ABSENT, status.presence)
        assertEquals(RecommendedStrategy.STRATEGY_B_MICROG_EXPERIMENTAL, DiagnosticsParser.recommendStrategy(status))
    }

    @Test
    fun parsesGrantedPermissionsFromDumpsys() {
        val dump = """
            User 0: ceDataInode=123 installed=true
              runtime permissions:
                android.permission.ACCESS_FINE_LOCATION: granted=true, flags=[ USER_SET ]
                android.permission.BLUETOOTH_CONNECT: granted=true
                android.permission.RECORD_AUDIO: granted=false
            User 999: ceDataInode=0 installed=false
              runtime permissions:
                android.permission.ACCESS_FINE_LOCATION: granted=false
        """.trimIndent()
        val expected = listOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.RECORD_AUDIO",
            "android.permission.POST_NOTIFICATIONS",
        )
        val (count, missing) = DiagnosticsParser.parseGrantedPermissions(dump, expected)
        assertEquals(2, count)
        assertEquals(
            listOf("android.permission.RECORD_AUDIO", "android.permission.POST_NOTIFICATIONS"),
            missing,
        )
    }

    @Test
    fun parsesAppOpAllowedAndDeniedOutputs() {
        assertTrue(DiagnosticsParser.parseAppOpAllowed("ACCESS_RESTRICTED_SETTINGS: allow"))
        assertTrue(DiagnosticsParser.parseAppOpAllowed("Uid mode: RUN_ANY_IN_BACKGROUND: allow; time=+5m"))
        assertFalse(DiagnosticsParser.parseAppOpAllowed("ACCESS_RESTRICTED_SETTINGS: ignore"))
        assertFalse(DiagnosticsParser.parseAppOpAllowed("RUN_ANY_IN_BACKGROUND: default"))
        assertFalse(DiagnosticsParser.parseAppOpAllowed("No operations."))
    }

    @Test
    fun detectsXiaomiDualAppsConflict() {
        val users = """
            Users:
              UserInfo{0:Owner:4c13} running
              UserInfo{999:XSpace:800010} running
        """.trimIndent()
        assertTrue(
            DiagnosticsParser.parseDualAppsConflict(
                pmListUsersOutput = users,
                dualUserPackagesOutput = "package:com.google.android.apps.maps\npackage:com.tencent.mm",
            ),
        )
        assertFalse(
            DiagnosticsParser.parseDualAppsConflict(
                pmListUsersOutput = users,
                dualUserPackagesOutput = "package:com.tencent.mm",
            ),
        )
        assertFalse(
            DiagnosticsParser.parseDualAppsConflict(
                pmListUsersOutput = "Users:\n  UserInfo{0:Owner:4c13} running",
                dualUserPackagesOutput = "package:com.google.android.projection.gearhead",
            ),
        )
    }
}
