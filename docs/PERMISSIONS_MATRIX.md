# Android Auto Permissions & Settings Matrix

Reference package: `com.google.android.projection.gearhead` (derived from `sn-00-x/aa4mg`'s `com.google.android.projection.gearhead.xml` and Android 13–15 AOSP permission definitions).

> **Legend — Real-Device Verification Status:**
> - `Pending (Phase 6)` — Not yet executed on a physical Xiaomi CN ROM device. Every row will be updated with actual `yes / no / failed + log` evidence once tested on hardware.

---

## 1. Dangerous (Runtime) Permissions — Grantable via `pm grant`

Requires **"USB debugging (Security settings)"** enabled on MIUI/HyperOS CN ROMs.

| Permission | Protection Level | ADB Command | Grantable via ADB? | Real-Device Verified |
|---|---|---|---|---|
| `android.permission.ACCESS_FINE_LOCATION` | `dangerous` | `pm grant <pkg> android.permission.ACCESS_FINE_LOCATION` | Yes | Pending (Phase 6) |
| `android.permission.ACCESS_COARSE_LOCATION` | `dangerous` | `pm grant <pkg> android.permission.ACCESS_COARSE_LOCATION` | Yes | Pending (Phase 6) |
| `android.permission.ACCESS_BACKGROUND_LOCATION` | `dangerous` | `pm grant <pkg> android.permission.ACCESS_BACKGROUND_LOCATION` | Yes | Pending (Phase 6) |
| `android.permission.RECORD_AUDIO` | `dangerous` | `pm grant <pkg> android.permission.RECORD_AUDIO` | Yes | Pending (Phase 6) |
| `android.permission.READ_PHONE_STATE` | `dangerous` | `pm grant <pkg> android.permission.READ_PHONE_STATE` | Yes | Pending (Phase 6) |
| `android.permission.CALL_PHONE` | `dangerous` | `pm grant <pkg> android.permission.CALL_PHONE` | Yes | Pending (Phase 6) |
| `android.permission.READ_CALL_LOG` | `dangerous` | `pm grant <pkg> android.permission.READ_CALL_LOG` | Yes | Pending (Phase 6) |
| `android.permission.READ_CONTACTS` | `dangerous` | `pm grant <pkg> android.permission.READ_CONTACTS` | Yes | Pending (Phase 6) |
| `android.permission.READ_CALENDAR` | `dangerous` | `pm grant <pkg> android.permission.READ_CALENDAR` | Yes | Pending (Phase 6) |
| `android.permission.SEND_SMS` | `dangerous` | `pm grant <pkg> android.permission.SEND_SMS` | Yes | Pending (Phase 6) |
| `android.permission.RECEIVE_SMS` | `dangerous` | `pm grant <pkg> android.permission.RECEIVE_SMS` | Yes | Pending (Phase 6) |
| `android.permission.BLUETOOTH_CONNECT` | `dangerous` | `pm grant <pkg> android.permission.BLUETOOTH_CONNECT` | Yes | Pending (Phase 6) |
| `android.permission.BLUETOOTH_SCAN` | `dangerous` | `pm grant <pkg> android.permission.BLUETOOTH_SCAN` | Yes | Pending (Phase 6) |
| `android.permission.NEARBY_WIFI_DEVICES` | `dangerous` | `pm grant <pkg> android.permission.NEARBY_WIFI_DEVICES` | Yes | Pending (Phase 6) |
| `android.permission.POST_NOTIFICATIONS` | `dangerous` | `pm grant <pkg> android.permission.POST_NOTIFICATIONS` | Yes | Pending (Phase 6) |

---

## 2. Development-Flagged & Special AppOp / Role Settings — Grantable via ADB

| Permission / Setting | Protection Level / Mechanism | ADB Command | Grantable via ADB? | Real-Device Verified |
|---|---|---|---|---|
| `android.permission.WRITE_SECURE_SETTINGS` | `signature\|privileged\|development` | `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS` | Yes (`development` flag) | Pending (Phase 6) |
| `android.permission.DUMP` | `signature\|privileged\|development` | `pm grant <pkg> android.permission.DUMP` | Yes (`development` flag) | Pending (Phase 6) |
| `android.permission.READ_LOGS` | `signature\|privileged\|development` | `pm grant <pkg> android.permission.READ_LOGS` | Yes (`development` flag) | Pending (Phase 6) |
| `android.permission.PACKAGE_USAGE_STATS` | `signature\|privileged\|development\|appop` | `appops set <pkg> GET_USAGE_STATS allow` | Yes | Pending (Phase 6) |
| `android.permission.SYSTEM_ALERT_WINDOW` | `signature\|preinstalled\|appop` | `appops set <pkg> SYSTEM_ALERT_WINDOW allow` | Yes | Pending (Phase 6) |
| `android.permission.WRITE_SETTINGS` | `signature\|preinstalled\|appop` | `appops set <pkg> WRITE_SETTINGS allow` | Yes | Pending (Phase 6) |
| `android.permission.MANAGE_EXTERNAL_STORAGE` | `signature\|appop` | `appops set <pkg> MANAGE_EXTERNAL_STORAGE allow` | Yes | Pending (Phase 6) |
| Restricted Settings (Android 13–15 sideload lock) | `appop` | `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow` | Yes | Pending (Phase 6) |
| Notification Listener Access | `NotificationManager` | `cmd notification allow_listener <pkg>/<listener_component>` | Yes | Pending (Phase 6) |
| Do Not Disturb (`ACCESS_NOTIFICATION_POLICY`) | `NotificationManager` | `cmd notification allow_dnd <pkg>` | Yes | Pending (Phase 6) |
| Doze Battery Whitelist | `DeviceIdleController` | `dumpsys deviceidle whitelist +<pkg>` | Yes | Pending (Phase 6) |
| Background Execution | `appop` | `cmd appops set <pkg> RUN_ANY_IN_BACKGROUND allow` | Yes | Pending (Phase 6) |
| MIUI Autostart | MIUI custom `appop` (`10008` / `AUTO_START`) | Test `cmd appops set <pkg> 10008 allow` or deep-link to `miui.intent.action.OP_AUTO_START` | Partial / Device-dependent | Pending (Phase 6) |
| Mock Location (fallback for GNSS relay only) | `appop` | `appops set io.github.intelgigabyte.xiaomitool android:mock_location allow` | Yes | Pending (Phase 7) |
| `SYSTEM_AUTOMOTIVE_PROJECTION` Role | `RoleManager` (`exclusive`) | `cmd role add-role-holder --user 0 android.app.role.SYSTEM_AUTOMOTIVE_PROJECTION <pkg>` | **Uncertain on CN ROM** (likely blocked by missing `GmsCnConfigOverlay` role definition) | Pending (Phase 3/6) |

---

## 3. Normal Permissions (Auto-Granted at Install Time)

`INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `CHANGE_NETWORK_STATE`, `BLUETOOTH`, `BLUETOOTH_ADMIN`, `WAKE_LOCK`, `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `QUERY_ALL_PACKAGES`, `REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE`.

---

## 4. Pure `signature|privileged` Permissions — **IMPOSSIBLE via ADB Shell Without Root**

These permissions are declared in `aa4mg`'s `com.google.android.projection.gearhead.xml`, carry **no** `development` or `appop` flag, and **cannot** be granted by `uid=2000` to a user-installed APK. Testing in Phases 6 & 8 will document which features degrade gracefully vs. hard-crash when each is denied.

| Permission | Protection Level | Functional Impact When Denied | Real-Device Verified |
|---|---|---|---|
| `android.permission.REQUEST_COMPANION_PROFILE_AUTOMOTIVE_PROJECTION` | `signature\|privileged\|role` | **Critical:** Often blocks head-unit projection startup on Android 13–15 unless granted via `SYSTEM_AUTOMOTIVE_PROJECTION` role. | Pending (Phase 6/8) |
| `android.permission.MANAGE_USB` | `signature\|privileged` | Automatic USB AOA accessory permission grant without user dialog. | Pending (Phase 8) |
| `android.permission.ADD_TRUSTED_DISPLAY` | `signature\|privileged` | Creating trusted virtual display for projection input/focus. | Pending (Phase 8) |
| `android.permission.ADD_ALWAYS_UNLOCKED_DISPLAY` | `signature\|privileged` | Keeping projected display active while phone screen is locked. | Pending (Phase 8) |
| `android.permission.CREATE_VIRTUAL_DEVICE` | `signature\|privileged` | Android 14+ virtual device companion projection APIs. | Pending (Phase 8) |
| `android.permission.ENTER_CAR_MODE_PRIORITIZED` | `signature\|privileged` | Priority car mode transitions. | Pending (Phase 8) |
| `android.permission.TOGGLE_AUTOMOTIVE_PROJECTION` | `signature\|privileged` | System-level projection state toggle (`UiModeManager`). | Pending (Phase 8) |
| `android.permission.CONTROL_INCALL_EXPERIENCE` | `signature\|privileged` | In-call UI routing & answering calls on head unit. | Pending (Phase 8) |
| `android.permission.CALL_PRIVILEGED` | `signature\|privileged` | Emergency/privileged dialing from head unit. | Pending (Phase 8) |
| `android.permission.MODIFY_PHONE_STATE` | `signature\|privileged` | Programmatic phone state control during calls. | Pending (Phase 8) |
| `android.permission.READ_PRIVILEGED_PHONE_STATE` | `signature\|privileged` | Privileged telephony identifiers & cellular state. | Pending (Phase 6/8) |
| `android.permission.BLUETOOTH_PRIVILEGED` | `signature\|privileged` | Auto-pairing Bluetooth HFP/A2DP with car head unit. | Pending (Phase 8) |
| `android.permission.CAPTURE_AUDIO_OUTPUT` | `signature\|privileged` | Capturing media audio stream for projection to head unit. | Pending (Phase 8) |
| `android.permission.MODIFY_AUDIO_ROUTING` | `signature\|privileged` | Routing navigation/media/call audio channels. | Pending (Phase 8) |
| `android.permission.START_ACTIVITIES_FROM_BACKGROUND` | `signature\|privileged` | Launching projection activities while phone is in background. | Pending (Phase 8) |
| `android.permission.LOCAL_MAC_ADDRESS` | `signature\|privileged` | Reading local Wi-Fi/BT MAC for wireless Android Auto handshake. | Pending (Phase 8) |
| `android.permission.LOCATION_HARDWARE` | `signature\|privileged` | Direct GNSS/car-sensor location hardware integration. | Pending (Phase 7/8) |
| `android.permission.CHANGE_COMPONENT_ENABLED_STATE` | `signature\|privileged` | Enabling/disabling internal components across packages. | Pending (Phase 6) |
| `android.permission.INTERACT_ACROSS_PROFILES` | `signature\|privileged` | Work profile calendar/contacts integration. | Pending (Phase 6) |
| `android.permission.UPDATE_APP_OPS_STATS` | `signature\|privileged` | Internal telemetry/app-ops accounting. | Pending (Phase 6) |
| `android.permission.ACTIVITY_EMBEDDING` | `signature\|privileged` | Multi-pane / Coolwalk split-screen activity embedding. | Pending (Phase 8) |
| `android.permission.MODIFY_DAY_NIGHT_MODE` | `signature\|privileged` | Syncing car headlights day/night theme. | Pending (Phase 8) |
| `android.permission.ASSOCIATE_COMPANION_DEVICES` | `signature\|privileged` | Silent companion device association. | Pending (Phase 8) |
| `android.permission.COMPANION_APPROVE_WIFI_CONNECTIONS` | `signature\|privileged` | Silent Wi-Fi Direct approval for wireless AA. | Pending (Phase 8) |
| `android.permission.REQUEST_COMPANION_SELF_MANAGED` | `signature\|privileged` | Self-managed companion device streaming. | Pending (Phase 8) |
