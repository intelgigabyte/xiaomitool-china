package io.github.intelgigabyte.xiaomitool.core.adb

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared reactive coordinator for on-device Wireless ADB state, pairing events, and command logs.
 */
@Singleton
class AdbSessionRepository @Inject constructor(
    private val adbClient: AdbClient,
) {
    private val _connectionState = MutableStateFlow<AdbConnectionState>(AdbConnectionState.Disconnected)
    val connectionState: StateFlow<AdbConnectionState> = _connectionState.asStateFlow()

    private val _commandLogs = MutableStateFlow<List<AdbCommandLog>>(emptyList())
    val commandLogs: StateFlow<List<AdbCommandLog>> = _commandLogs.asStateFlow()

    val isConnected: Boolean
        get() = adbClient.isConnected && _connectionState.value is AdbConnectionState.Connected

    fun markPairingListening() {
        if (!isConnected) {
            _connectionState.value = AdbConnectionState.PairingListening
        }
    }

    fun markPairingPortFound(host: String, port: Int) {
        if (!isConnected) {
            _connectionState.value = AdbConnectionState.PairingFound(host, port)
        }
    }

    fun markError(reason: String, requiresSecuritySettings: Boolean = false) {
        _connectionState.value = AdbConnectionState.Error(reason, requiresSecuritySettings)
    }

    suspend fun pairAndConnect(host: String, port: Int, pairingCode: String): Result<AdbConnectionState.Connected> {
        _connectionState.value = AdbConnectionState.Connecting
        val pairResult = adbClient.pair(host, port, pairingCode)
        if (pairResult.isFailure) {
            val msg = pairResult.exceptionOrNull()?.message ?: "Pairing failed"
            _connectionState.value = AdbConnectionState.Error(msg)
            appendLog("adb pair $host:$port ******", -1, msg, false)
            return Result.failure(pairResult.exceptionOrNull() ?: IllegalStateException(msg))
        }
        appendLog("adb pair $host:$port ******", 0, "Successfully paired with $host:$port", false)
        return autoConnect()
    }

    suspend fun autoConnect(timeoutMs: Long = 10_000L): Result<AdbConnectionState.Connected> {
        _connectionState.value = AdbConnectionState.Connecting
        val conn = adbClient.autoConnect(timeoutMs)
        if (conn.isFailure) {
            val msg = conn.exceptionOrNull()?.message ?: "Auto-connect failed"
            _connectionState.value = AdbConnectionState.Error(msg)
            appendLog("adb autoConnect", -1, msg, false)
            return Result.failure(conn.exceptionOrNull() ?: IllegalStateException(msg))
        }
        val (host, port) = conn.getOrThrow()
        return verifyIdentityAndMarkConnected(host, port)
    }

    suspend fun connectManual(host: String, port: Int): Result<AdbConnectionState.Connected> {
        _connectionState.value = AdbConnectionState.Connecting
        val conn = adbClient.connect(host, port)
        if (conn.isFailure) {
            val msg = conn.exceptionOrNull()?.message ?: "Connect failed"
            _connectionState.value = AdbConnectionState.Error(msg)
            appendLog("adb connect $host:$port", -1, msg, false)
            return Result.failure(conn.exceptionOrNull() ?: IllegalStateException(msg))
        }
        return verifyIdentityAndMarkConnected(host, port)
    }

    private suspend fun verifyIdentityAndMarkConnected(
        host: String,
        port: Int,
    ): Result<AdbConnectionState.Connected> {
        val idResult = runShell("id")
        if (idResult.isFailure) {
            val msg = idResult.exceptionOrNull()?.message ?: "Failed to verify shell identity"
            _connectionState.value = AdbConnectionState.Error(msg)
            return Result.failure(idResult.exceptionOrNull() ?: IllegalStateException(msg))
        }
        val shellRes = idResult.getOrThrow()
        val uidMatch = Regex("""uid=(\d+)""").find(shellRes.stdout)
        val uid = uidMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
        val connected = AdbConnectionState.Connected(
            host = host,
            port = port,
            shellUid = uid,
            idSummary = shellRes.stdout.lineSequence().firstOrNull().orEmpty(),
        )
        _connectionState.value = connected
        return Result.success(connected)
    }

    suspend fun runShell(command: String, timeoutMs: Long = 20_000L): Result<ShellResult> {
        val result = adbClient.runShell(command, timeoutMs)
        result.onSuccess { shell ->
            appendLog(
                command = command,
                exitCode = shell.exitCode,
                output = shell.stdout.ifBlank { shell.stderr }.take(600),
                securityBlocked = shell.isXiaomiSecuritySettingsBlocked,
            )
        }.onFailure { err ->
            appendLog(
                command = command,
                exitCode = -1,
                output = err.message ?: err.javaClass.simpleName,
                securityBlocked = false,
            )
        }
        return result
    }

    suspend fun writeRemoteFile(
        inputStream: InputStream,
        remotePath: String,
        totalBytes: Long = -1L,
        onProgress: (Long) -> Unit = {},
    ): Result<Long> {
        val res = adbClient.writeRemoteFile(inputStream, remotePath, totalBytes, onProgress)
        res.onSuccess { bytes ->
            appendLog("adb push -> $remotePath", 0, "Transferred $bytes bytes", false)
        }.onFailure { err ->
            appendLog("adb push -> $remotePath", -1, err.message ?: "Transfer failed", false)
        }
        return res
    }

    suspend fun disconnect() {
        adbClient.disconnect()
        _connectionState.value = AdbConnectionState.Disconnected
        appendLog("adb disconnect", 0, "Disconnected", false)
    }

    fun clearLogs() {
        _commandLogs.value = emptyList()
    }

    private fun appendLog(
        command: String,
        exitCode: Int,
        output: String,
        securityBlocked: Boolean,
    ) {
        _commandLogs.update { list ->
            val next = list + AdbCommandLog(
                timestampMs = System.currentTimeMillis(),
                command = command,
                exitCode = exitCode,
                outputPreview = output,
                securityBlocked = securityBlocked,
            )
            if (next.size > 150) next.takeLast(150) else next
        }
    }
}
