package io.github.intelgigabyte.xiaomitool.core.adb

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unified privilege session coordinator supporting BOTH:
 * 1. **Shizuku (`RikkaApps/Shizuku`)** via [ShizukuPrivilegeBridge] (`IXiaomiToolService` UserService daemon)
 * 2. **Built-in On-Device Wireless ADB** via [AdbClient] (`XiaomiAdbManager` + `XiaomiAdbMdns`)
 *
 * All downstream engines (diagnostics, HyperOS FCM/Greezer unblocker, microG installer, Android Auto
 * role/CDM configurator) execute transparently over whichever non-root `uid=2000` backend is active.
 */
@Singleton
class AdbSessionRepository @Inject constructor(
    private val adbClient: AdbClient,
    private val shizukuBridge: ShizukuPrivilegeBridge,
) {
    private val _connectionState = MutableStateFlow<AdbConnectionState>(AdbConnectionState.Disconnected)
    val connectionState: StateFlow<AdbConnectionState> = _connectionState.asStateFlow()

    private val _commandLogs = MutableStateFlow<List<AdbCommandLog>>(emptyList())
    val commandLogs: StateFlow<List<AdbCommandLog>> = _commandLogs.asStateFlow()

    val shizukuStatus: StateFlow<ShizukuStatus> = shizukuBridge.status

    val activeBackend: PrivilegeBackend
        get() = when {
            shizukuBridge.isBound && (_connectionState.value as? AdbConnectionState.Connected)?.backend == PrivilegeBackend.SHIZUKU_BINDER ->
                PrivilegeBackend.SHIZUKU_BINDER
            adbClient.isConnected && _connectionState.value is AdbConnectionState.Connected ->
                PrivilegeBackend.WIRELESS_ADB
            shizukuBridge.isBound ->
                PrivilegeBackend.SHIZUKU_BINDER
            else -> PrivilegeBackend.NONE
        }

    val isConnected: Boolean
        get() = activeBackend != PrivilegeBackend.NONE && _connectionState.value is AdbConnectionState.Connected

    val hasPairedHistory: Boolean
        get() = adbClient.hasPairedHistory

    fun detectLocalHostIp(): String = adbClient.detectLocalHostIp()

    fun refreshShizukuStatus(): ShizukuStatus = shizukuBridge.refreshStatus()

    fun requestShizukuPermission(onGranted: () -> Unit = {}): Result<Unit> {
        shizukuBridge.onPermissionGrantedCallback = onGranted
        return shizukuBridge.requestShizukuPermission()
    }

    /**
     * Connects to Shizuku's `uid=2000` Binder UserService in 1 tap (zero Wireless ADB pairing needed
     * when Shizuku is already running on the device).
     */
    suspend fun connectViaShizuku(): Result<AdbConnectionState.Connected> {
        _connectionState.value = AdbConnectionState.Connecting
        val bindRes = shizukuBridge.bindPrivilegeService()
        if (bindRes.isFailure) {
            val msg = bindRes.exceptionOrNull()?.message ?: "Failed to bind Shizuku UserService"
            _connectionState.value = AdbConnectionState.Error(msg)
            appendLog("shizuku bindUserService", -1, msg, false)
            return Result.failure(bindRes.exceptionOrNull() ?: IllegalStateException(msg))
        }
        val bound = bindRes.getOrThrow()
        val idRes = shizukuBridge.runShellViaShizuku("id")
        val idLine = idRes.getOrNull()?.stdout?.lineSequence()?.firstOrNull().orEmpty()
        val connected = AdbConnectionState.Connected(
            host = "shizuku",
            port = 0,
            shellUid = bound.uid,
            idSummary = idLine.ifBlank { "uid=${bound.uid}(shizuku)" },
            backend = PrivilegeBackend.SHIZUKU_BINDER,
        )
        _connectionState.value = connected
        appendLog("shizuku bindUserService", 0, "Bound XiaomiToolUserService (uid=${bound.uid})", false)
        return Result.success(connected)
    }

    suspend fun setShizukuHyperOsFcmGuard(enabled: Boolean): Result<ShizukuStatus.Bound> {
        val res = shizukuBridge.setHyperOsFcmGuard(enabled)
        res.onSuccess { st ->
            appendLog(
                "shizuku milletGuard=$enabled",
                0,
                "HyperOS Millet/Greezer FCM Watchdog active=${st.fcmGuardActive} (repairs=${st.guardRepairCount})",
                false,
            )
        }.onFailure { err ->
            appendLog("shizuku milletGuard=$enabled", -1, err.message ?: "Watchdog toggle failed", false)
        }
        return res
    }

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

    fun markDisconnectedIfIdle() {
        if (!isConnected && _connectionState.value !is AdbConnectionState.Connecting) {
            _connectionState.value = AdbConnectionState.Disconnected
        }
    }

    fun markError(reason: String, requiresSecuritySettings: Boolean = false) {
        _connectionState.value = AdbConnectionState.Error(reason, requiresSecuritySettings)
    }

    /**
     * Pairs with [host]:[port] using the 6-digit [pairingCode], then connects to Wireless ADB
     * with automatic retry/backoff while `adbd` brings up the `_adb-tls-connect._tcp` listener.
     */
    suspend fun pairAndConnect(host: String, port: Int, pairingCode: String): Result<AdbConnectionState.Connected> {
        _connectionState.value = AdbConnectionState.Connecting
        val pairResult = adbClient.pair(host, port, pairingCode)
        if (pairResult.isFailure) {
            val msg = pairResult.exceptionOrNull()?.message ?: "Pairing failed"
            _connectionState.value = AdbConnectionState.Error(msg)
            appendLog("adb pair $host:$port ******", -1, msg, false)
            return Result.failure(pairResult.exceptionOrNull() ?: IllegalStateException(msg))
        }
        appendLog("adb pair $host:$port ******", 0, "Paired successfully on port $port", false)

        var lastConnFailure: Result<AdbConnectionState.Connected>? = null
        val retryDelaysMs = longArrayOf(350L, 900L, 1500L)
        for (attempt in retryDelaysMs.indices) {
            delay(retryDelaysMs[attempt])
            val connRes = autoConnect(timeoutMs = 7_500L)
            if (connRes.isSuccess) {
                return connRes
            }
            lastConnFailure = connRes
        }
        return lastConnFailure ?: autoConnect(timeoutMs = 8_000L)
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
        return verifyIdentityAndMarkConnected(host, port, PrivilegeBackend.WIRELESS_ADB)
    }

    /**
     * Silent background reconnect on launch/resume: prefers Shizuku if already authorized & running,
     * otherwise silently reconnects Wireless ADB if previously paired.
     */
    suspend fun trySilentAutoConnect(timeoutMs: Long = 4_500L): Result<AdbConnectionState.Connected> {
        if (isConnected) {
            return Result.success(_connectionState.value as AdbConnectionState.Connected)
        }
        val current = _connectionState.value
        if (current is AdbConnectionState.PairingListening ||
            current is AdbConnectionState.PairingFound ||
            current is AdbConnectionState.Connecting
        ) {
            return Result.failure(IllegalStateException("Privilege session busy"))
        }

        // Priority 1: If Shizuku is running and already granted permission to our app, bind silently!
        val shizukuSt = shizukuBridge.refreshStatus()
        if (shizukuSt is ShizukuStatus.ReadyToBind || shizukuSt is ShizukuStatus.Bound) {
            val shizukuConn = connectViaShizuku()
            if (shizukuConn.isSuccess) return shizukuConn
        }

        // Priority 2: If Wireless ADB was previously paired, try silent reconnect
        if (!adbClient.hasPairedHistory) {
            return Result.failure(IllegalStateException("No prior Wireless ADB pairing"))
        }
        val conn = adbClient.autoConnect(timeoutMs)
        if (conn.isFailure) {
            return Result.failure(conn.exceptionOrNull() ?: IllegalStateException("Silent connect skipped"))
        }
        val (host, port) = conn.getOrThrow()
        return verifyIdentityAndMarkConnected(host, port, PrivilegeBackend.WIRELESS_ADB)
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
        return verifyIdentityAndMarkConnected(
            adbClient.detectLocalHostIp().ifBlank { host },
            port,
            PrivilegeBackend.WIRELESS_ADB,
        )
    }

    private suspend fun verifyIdentityAndMarkConnected(
        host: String,
        port: Int,
        backend: PrivilegeBackend,
    ): Result<AdbConnectionState.Connected> {
        val idResult = adbClient.runShell("id")
        if (idResult.isFailure) {
            val msg = idResult.exceptionOrNull()?.message ?: "Failed to verify shell identity"
            _connectionState.value = AdbConnectionState.Error(msg)
            return Result.failure(idResult.exceptionOrNull() ?: IllegalStateException(msg))
        }
        val shellRes = idResult.getOrThrow()
        appendLog("id", shellRes.exitCode, shellRes.stdout.take(200), false)
        val uidMatch = Regex("""uid=(\d+)""").find(shellRes.stdout)
        val uid = uidMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
        val connected = AdbConnectionState.Connected(
            host = host,
            port = port,
            shellUid = uid,
            idSummary = shellRes.stdout.lineSequence().firstOrNull().orEmpty(),
            backend = backend,
        )
        _connectionState.value = connected
        return Result.success(connected)
    }

    suspend fun runShell(command: String, timeoutMs: Long = 20_000L): Result<ShellResult> {
        val useShizuku = activeBackend == PrivilegeBackend.SHIZUKU_BINDER
        val result = if (useShizuku) {
            shizukuBridge.runShellViaShizuku(command, timeoutMs)
        } else {
            adbClient.runShell(command, timeoutMs)
        }
        val prefix = if (useShizuku) "[shizuku] " else ""
        result.onSuccess { shell ->
            appendLog(
                command = "$prefix$command",
                exitCode = shell.exitCode,
                output = shell.stdout.ifBlank { shell.stderr }.take(2000),
                securityBlocked = shell.isXiaomiSecuritySettingsBlocked,
            )
        }.onFailure { err ->
            if (!useShizuku && (!adbClient.isConnected || err is IOException)) {
                _connectionState.value = AdbConnectionState.Disconnected
            } else if (useShizuku && !shizukuBridge.isBound) {
                _connectionState.value = AdbConnectionState.Disconnected
            }
            appendLog(
                command = "$prefix$command",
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
        val useShizuku = activeBackend == PrivilegeBackend.SHIZUKU_BINDER
        val res = if (useShizuku) {
            shizukuBridge.writeRemoteFileViaShizuku(inputStream, remotePath, totalBytes, onProgress)
        } else {
            adbClient.writeRemoteFile(inputStream, remotePath, totalBytes, onProgress)
        }
        val tag = if (useShizuku) "shizuku push" else "adb push"
        res.onSuccess { bytes ->
            appendLog("$tag -> $remotePath", 0, "Transferred $bytes bytes", false)
        }.onFailure { err ->
            appendLog("$tag -> $remotePath", -1, err.message ?: "Transfer failed", false)
        }
        return res
    }

    suspend fun disconnect() {
        if (activeBackend == PrivilegeBackend.SHIZUKU_BINDER) {
            shizukuBridge.unbindService(stopDaemon = false)
            appendLog("shizuku unbind", 0, "Detached Shizuku session", false)
        } else {
            adbClient.disconnect()
            appendLog("adb disconnect", 0, "Disconnected Wireless ADB", false)
        }
        _connectionState.value = AdbConnectionState.Disconnected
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
            if (next.size > 400) next.takeLast(400) else next
        }
    }
}
