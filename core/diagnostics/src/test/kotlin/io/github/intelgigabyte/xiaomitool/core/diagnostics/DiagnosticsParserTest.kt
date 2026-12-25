package io.github.intelgigabyte.xiaomitool.core.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
                appId=10142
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
        assertEquals(10142, DiagnosticsParser.parsePackageUid(dualAppsDumpsys))
    }

    @Test
    fun recognizesUpdatedSystemAppBackedByProductPrivAppStubAndInstallerOrigin() {
        val updatedGmsDump = """
            Packages:
              Package [com.google.android.gms] (99aabb):
                codePath=/data/app/~~abc/com.google.android.gms-xyz
                versionName=25.09.34
                pkgFlags=[ UPDATED_SYSTEM_APP HAS_CODE PERSISTENT ]
                installerPackageName=com.android.vending
                User 0: ceDataInode=123 installed=true hidden=false enabled=1
            Hidden system packages:
              Package [com.google.android.gms] (112233):
                codePath=/product/priv-app/GmsCore
                pkgFlags=[ SYSTEM HAS_CODE ]
        """.trimIndent()

        val status = DiagnosticsParser.parseGmsDumpsys(updatedGmsDump)
        assertEquals(GmsPresence.PRIVILEGED_ENABLED, status.presence)
        assertTrue(status.isSystem)
        assertTrue(status.isPrivileged)
        assertTrue(status.isEnabled)
        assertEquals("com.android.vending", status.installerPackageName)

        val paths = DiagnosticsParser.parsePmPaths(
            "package:/data/app/~~abc/base.apk\npackage:/data/app/~~abc/split_config.arm64_v8a.apk\n",
        )
        assertEquals(2, paths.size)
    }

    @Test
    fun parsesAndMergesMilletNoRestrictAllowlistPreservingUserPackages() {
        val existing = "com.tencent.mm, com.android.vending"
        val parsed = DiagnosticsParser.parseMilletNoRestrictList(existing)
        assertEquals(setOf("com.tencent.mm", "com.android.vending"), parsed)

        val merged = DiagnosticsParser.mergeMilletNoRestrictList(
            rawCurrent = existing,
            requiredPackages = listOf("com.google.android.gms", "com.android.vending", "com.google.android.projection.gearhead"),
        )
        assertEquals(
            "com.tencent.mm,com.android.vending,com.google.android.gms,com.google.android.projection.gearhead",
            merged,
        )
        assertTrue(DiagnosticsParser.parseMilletNoRestrictList("null").isEmpty())
    }

    @Test
    fun parsesHyperOsGreezerAndFcmStatus() {
        assertEquals(true, DiagnosticsParser.parseGreezerGmsLimitEnabled("ImmobulusMode:\n  mGmsLimitEnabled = true\n"))
        assertEquals(false, DiagnosticsParser.parseGreezerGmsLimitEnabled("ImmobulusMode:\n  mGmsLimitEnabled=false\n"))
        assertNull(DiagnosticsParser.parseGreezerGmsLimitEnabled("Service greezer: not found"))

        val fcmOk = DiagnosticsParser.parseFcmStatus("Connected to mtalk.google.com/142.250.107.188:5228")
        assertTrue(fcmOk.connected)

        val fcmFrozen = DiagnosticsParser.parseFcmStatus("Not connected. Last disconnect: ERR_IO_FIN")
        assertFalse(fcmFrozen.connected)
        assertTrue(fcmFrozen.hasErrIoFin)
    }

    @Test
    fun parsesCnRestrictionFeaturesOverlaysAndBluetoothDevices() {
        val features = DiagnosticsParser.parseCnGoogleRestrictionFeatures(
            "feature:android.hardware.wifi\nfeature:cn.google.services\nfeature:com.google.android.feature.SERVICES_RESTRICTED",
        )
        assertEquals(listOf("cn.google.services", "com.google.android.feature.SERVICES_RESTRICTED"), features)

        val overlays = DiagnosticsParser.parseCnOverlays(
            """
            android
              --- com.miui.system.overlay
              [x] com.miui.gmscnconfigoverlay
              --- com.android.internal.gmscn.static
            """.trimIndent(),
        )
        assertEquals(listOf("com.miui.gmscnconfigoverlay"), overlays.mutableOverlays)
        assertEquals(listOf("com.android.internal.gmscn.static"), overlays.staticOverlays)

        val bt = DiagnosticsParser.parseBondedBluetoothDevices(
            """
            Bonded devices:
              A4:C1:38:9B:12:04 [BR/EDR] (Mazda Connect)
              11:22:33:44:55:66 [DUAL] Kia HeadUnit
            """.trimIndent(),
        )
        assertEquals(2, bt.size)
        assertEquals("A4:C1:38:9B:12:04", bt[0].macAddress)
        assertEquals("Mazda Connect", bt[0].name)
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
    }

    @Test
    fun parsesUsbAccessoryHandlerHeadUnit5277AndDisabledProjectionComponents() {
        assertFalse(DiagnosticsParser.parseUsbAccessoryHandlerActive("No activities found"))
        assertTrue(
            DiagnosticsParser.parseUsbAccessoryHandlerActive(
                "1 activity found:\n  com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl",
            ),
        )

        val procTcp6 = "  sl  local_address                         remote_address                        st\n" +
            "   4: 00000000000000000000000000000000:149D 00000000000000000000000000000000:0000 0A 00000000:00000000"
        assertTrue(DiagnosticsParser.parseHeadUnitServerListening(procTcp6))
        assertFalse(
            DiagnosticsParser.parseHeadUnitServerListening(
                "   4: 00000000:0050 00000000:0000 0A",
            ),
        )

        val aaDump = """
            Activity Resolver Table:
              8a1b2c com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl filter 12345
              9d8e7f com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiverTPlus filter 54321
            User 0: ceDataInode=123 installed=true
              disabledComponents:
                com.google.android.gearhead.vanagon.VnLaunchPadActivity
              runtime permissions:
        """.trimIndent()
        val comps = DiagnosticsParser.discoverProjectionComponentsToEnable(
            aaDump,
            "com.google.android.projection.gearhead",
        )
        assertTrue(
            comps.contains("com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl"),
        )
        assertTrue(
            comps.contains("com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiverTPlus"),
        )
        assertTrue(
            comps.contains("com.google.android.projection.gearhead/com.google.android.gearhead.vanagon.VnLaunchPadActivity"),
        )
    }
}
