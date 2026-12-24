package io.github.intelgigabyte.xiaomitool.core.adb

/**
 * mDNS service types announced by Android 11+ Wireless Debugging.
 */
object AdbMdnsServices {
    const val PAIRING_SERVICE_TYPE = "_adb-tls-pairing._tcp."
    const val CONNECT_SERVICE_TYPE = "_adb-tls-connect._tcp."
}

/**
 * Result of executing an ADB shell command with exit code and captured output.
 */
data class ShellResult(
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
) {
    val isSuccess: Boolean get() = exitCode == 0

    /**
     * Detects Xiaomi MIUI/HyperOS refusal caused by "USB debugging (Security settings)" being off.
     */
    val isXiaomiSecuritySettingsBlocked: Boolean
        get() {
            val combined = "$stdout\n$stderr"
            return combined.contains("SecurityException", ignoreCase = true) &&
                (
                    combined.contains("Permission denial", ignoreCase = true) ||
                        combined.contains("INJECT_EVENTS", ignoreCase = true) ||
                        combined.contains("neither user 2000", ignoreCase = true) ||
                        combined.contains("not allowed to perform", ignoreCase = true)
                    )
        }
}

sealed interface AdbConnectionState {
    data object Disconnected : AdbConnectionState
    data object Discovering : AdbConnectionState
    data class PairingRequired(val host: String, val port: Int) : AdbConnectionState
    data class Connected(val host: String, val port: Int, val shellUid: Int) : AdbConnectionState
    data class Error(val reason: String, val requiresSecuritySettings: Boolean = false) : AdbConnectionState
}

/**
 * Abstraction for on-device ADB TLS pairing and shell execution (full implementation in Phase 2).
 */
interface AdbClient {
    suspend fun pair(host: String, port: Int, pairingCode: String): Result<Unit>
    suspend fun connect(host: String, port: Int): Result<Unit>
    suspend fun runShell(command: String): Result<ShellResult>
    suspend fun disconnect()
}
