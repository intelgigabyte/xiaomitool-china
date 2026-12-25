package io.github.intelgigabyte.xiaomitool.core.adb

import java.io.InputStream

/**
 * mDNS service types announced by Android 11+ Wireless Debugging.
 */
object AdbMdnsServices {
    const val PAIRING_SERVICE_TYPE = "_adb-tls-pairing._tcp"
    const val CONNECT_SERVICE_TYPE = "_adb-tls-connect._tcp"
}

enum class PrivilegeBackend {
    NONE,
    SHIZUKU_BINDER,
    WIRELESS_ADB,
}

sealed interface ShizukuStatus {
    data object NotInstalled : ShizukuStatus
    data object InstalledNotRunning : ShizukuStatus
    data object PermissionRequired : ShizukuStatus
    data class ReadyToBind(val serverUid: Int) : ShizukuStatus
    data class Bound(
        val uid: Int,
        val fcmGuardActive: Boolean,
        val guardRepairCount: Int,
    ) : ShizukuStatus
}

/**
 * Single executed ADB / Shizuku shell command log entry for the live diagnostics console.
 */
data class AdbCommandLog(
    val timestampMs: Long,
    val command: String,
    val exitCode: Int,
    val outputPreview: String,
    val securityBlocked: Boolean,
)

/**
 * Result of executing an ADB or Shizuku shell command with exit code and captured output.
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
                        combined.contains("not allowed to perform", ignoreCase = true) ||
                        combined.contains("adbinput", ignoreCase = true)
                    )
        }

    companion object {
        const val EXIT_CODE_MARKER = "__XT_EC__:"

        /**
         * Parses shell output produced by `<command>; echo "__XT_EC__:$?"`.
         */
        fun parseMarkedOutput(command: String, rawOutput: String): ShellResult {
            val normalized = rawOutput.replace("\r\n", "\n")
            val markerIdx = normalized.lastIndexOf(EXIT_CODE_MARKER)
            if (markerIdx < 0) {
                return ShellResult(
                    command = command,
                    exitCode = if (normalized.isBlank()) 0 else -1,
                    stdout = normalized.trim(),
                    stderr = "",
                )
            }
            val body = normalized.substring(0, markerIdx).trimEnd()
            val afterMarker = normalized.substring(markerIdx + EXIT_CODE_MARKER.length).trim()
            val codeToken = afterMarker.lineSequence().firstOrNull()?.trim()?.toIntOrNull() ?: -1
            return ShellResult(
                command = command,
                exitCode = codeToken,
                stdout = body,
                stderr = if (codeToken != 0 && body.contains("Exception", ignoreCase = true)) body else "",
            )
        }
    }
}

sealed interface AdbConnectionState {
    data object Disconnected : AdbConnectionState
    data object PairingListening : AdbConnectionState
    data class PairingFound(val host: String, val port: Int) : AdbConnectionState
    data object Connecting : AdbConnectionState
    data class Connected(
        val host: String,
        val port: Int,
        val shellUid: Int,
        val idSummary: String,
        val backend: PrivilegeBackend = PrivilegeBackend.WIRELESS_ADB,
    ) : AdbConnectionState
    data class Error(val reason: String, val requiresSecuritySettings: Boolean = false) : AdbConnectionState
}

/**
 * Abstraction for on-device ADB TLS pairing, shell execution, and binary file transfer.
 */
interface AdbClient {
    val isConnected: Boolean
    val hasPairedHistory: Boolean
    fun detectLocalHostIp(): String
    suspend fun pair(host: String, port: Int, pairingCode: String): Result<Unit>
    suspend fun autoConnect(timeoutMs: Long = 10_000L): Result<Pair<String, Int>>
    suspend fun connect(host: String, port: Int): Result<Unit>
    suspend fun runShell(command: String, timeoutMs: Long = 20_000L): Result<ShellResult>
    suspend fun writeRemoteFile(
        inputStream: InputStream,
        remotePath: String,
        totalBytes: Long = -1L,
        onProgress: (Long) -> Unit = {},
    ): Result<Long>
    suspend fun disconnect()
}
