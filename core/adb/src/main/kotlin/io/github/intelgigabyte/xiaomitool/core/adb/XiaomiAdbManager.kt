package io.github.intelgigabyte.xiaomitool.core.adb

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete on-device ADB TLSv1.3 / SPAKE2 client backed by libadb-android + Conscrypt,
 * paired with [XiaomiAdbMdns] so discovery and connection work reliably on Xiaomi/Redmi HyperOS.
 */
@Singleton
class XiaomiAdbManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyManager: AdbKeyManager,
) : AdbClient {

    private val ioMutex = Mutex()
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Volatile
    private var internalManager: InternalConnectionManager? = null

    @Volatile
    private var connectedEndpoint: Pair<String, Int>? = null

    private fun manager(): InternalConnectionManager {
        internalManager?.let { return it }
        return synchronized(this) {
            internalManager ?: run {
                val (key, cert) = keyManager.getOrCreateKeyPair()
                InternalConnectionManager(key, cert).also { internalManager = it }
            }
        }
    }

    override val isConnected: Boolean
        get() = runCatching { internalManager?.isConnected == true }.getOrDefault(false)

    override val hasPairedHistory: Boolean
        get() = prefs.getBoolean(KEY_HAS_PAIRED, false)

    override fun detectLocalHostIp(): String =
        AdbNetworkUtils.getActiveWifiIpv4(context) ?: "127.0.0.1"

    override suspend fun pair(host: String, port: Int, pairingCode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    val cleanCode = pairingCode.filter { it.isDigit() }
                    require(cleanCode.length == 6) { "Pairing code must be 6 digits." }
                    require(port in 1..65535) { "Invalid pairing port: $port" }

                    val mgr = manager()
                    val candidates = AdbNetworkUtils.buildCandidateHosts(context, host, port)
                    var lastError: Throwable? = null
                    var pairedOk = false

                    for (candidateHost in candidates) {
                        try {
                            if (mgr.pair(candidateHost, port, cleanCode)) {
                                pairedOk = true
                                prefs.edit()
                                    .putBoolean(KEY_HAS_PAIRED, true)
                                    .putString(KEY_LAST_HOST, candidateHost)
                                    .apply()
                                break
                            }
                        } catch (t: Throwable) {
                            lastError = t
                            if (!isRetryableSocketRefusal(t)) {
                                break
                            }
                        }
                    }

                    if (!pairedOk) {
                        val detail = lastError?.message?.takeIf { it.isNotBlank() }
                            ?: "rejected 6-digit code or pairing dialog closed"
                        error("ADB pairing failed on port $port ($detail).")
                    }
                }
            }
        }

    override suspend fun autoConnect(timeoutMs: Long): Result<Pair<String, Int>> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    val mgr = manager()
                    if (mgr.isConnected) {
                        connectedEndpoint?.let { return@runCatching it }
                        val fallbackHost = mgr.hostAddress ?: detectLocalHostIp()
                        return@runCatching fallbackHost to 0
                    }

                    // Fast path: check if the last known Wireless Debugging connect port is still active
                    val cachedPort = prefs.getInt(KEY_LAST_CONNECT_PORT, -1)
                    if (cachedPort in 1024..65535) {
                        val listeningHost = AdbNetworkUtils.findListeningLocalHost(context, null, cachedPort)
                        if (listeningHost != null) {
                            val quickOk = runCatching {
                                connectWithFallbacksLocked(mgr, listeningHost, cachedPort)
                            }.getOrNull()
                            if (quickOk != null) {
                                return@runCatching quickOk
                            }
                        }
                    }

                    // Full mDNS discovery via XiaomiAdbMdns (acquires MulticastLock + tests actual Wi-Fi interface)
                    val discoveredChannel = Channel<Pair<String, Int>>(Channel.CONFLATED)
                    val mdns = XiaomiAdbMdns(
                        context = context,
                        serviceType = XiaomiAdbMdns.SERVICE_CONNECT,
                        onServiceFound = { foundHost, foundPort ->
                            discoveredChannel.trySend(foundHost to foundPort)
                        },
                    )

                    var pairingRequiredError: AdbPairingRequiredException? = null
                    var lastConnectError: Throwable? = null

                    try {
                        mdns.start()
                        val connected = withTimeoutOrNull(timeoutMs) {
                            for ((foundHost, foundPort) in discoveredChannel) {
                                try {
                                    return@withTimeoutOrNull connectWithFallbacksLocked(mgr, foundHost, foundPort)
                                } catch (pairReq: AdbPairingRequiredException) {
                                    pairingRequiredError = pairReq
                                    return@withTimeoutOrNull null
                                } catch (t: Throwable) {
                                    if (t.cause is AdbPairingRequiredException) {
                                        pairingRequiredError = t.cause as AdbPairingRequiredException
                                        return@withTimeoutOrNull null
                                    }
                                    lastConnectError = t
                                }
                            }
                            null
                        }

                        if (connected != null) {
                            return@runCatching connected
                        }
                    } finally {
                        mdns.stop()
                        discoveredChannel.close()
                    }

                    if (pairingRequiredError != null) {
                        prefs.edit().putBoolean(KEY_HAS_PAIRED, false).apply()
                        error("Wireless ADB requires pairing first. Tap 'Pair Wireless ADB' and enter the 6-digit code.")
                    }

                    val extra = lastConnectError?.message?.let { " ($it)" }.orEmpty()
                    error("Could not find an active Wireless Debugging port$extra. Make sure Wi-Fi and Wireless debugging are turned ON.")
                }
            }
        }

    override suspend fun connect(host: String, port: Int): Result<Unit> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    require(port in 1..65535) { "Invalid ADB port: $port" }
                    val mgr = manager()
                    runCatching { if (mgr.isConnected) mgr.disconnect() }
                    connectedEndpoint = null
                    connectWithFallbacksLocked(mgr, host, port)
                    Unit
                }
            }
        }

    private fun connectWithFallbacksLocked(
        mgr: InternalConnectionManager,
        requestedHost: String,
        port: Int,
    ): Pair<String, Int> {
        val candidates = AdbNetworkUtils.buildCandidateHosts(context, requestedHost, port)
        var lastErr: Throwable? = null

        for (candidateHost in candidates) {
            try {
                runCatching { if (mgr.isConnected) mgr.disconnect() }
                val ok = mgr.connect(candidateHost, port)
                if (ok && mgr.isConnected) {
                    val endpoint = candidateHost to port
                    connectedEndpoint = endpoint
                    prefs.edit()
                        .putBoolean(KEY_HAS_PAIRED, true)
                        .putString(KEY_LAST_HOST, candidateHost)
                        .putInt(KEY_LAST_CONNECT_PORT, port)
                        .apply()
                    return endpoint
                }
            } catch (pairReq: AdbPairingRequiredException) {
                throw pairReq
            } catch (t: Throwable) {
                if (t.cause is AdbPairingRequiredException) {
                    throw t.cause as AdbPairingRequiredException
                }
                lastErr = t
                if (!isRetryableSocketRefusal(t)) {
                    break
                }
            }
        }

        val reason = lastErr?.message?.takeIf { it.isNotBlank() }
            ?: "connection refused or device not paired yet"
        error("Failed to connect to Wireless ADB on port $port ($reason).")
    }

    private fun isRetryableSocketRefusal(t: Throwable): Boolean {
        if (t is ConnectException) return true
        if (t.cause is ConnectException) return true
        val msg = "${t.message} ${t.cause?.message}".lowercase()
        return msg.contains("econnrefused") ||
            msg.contains("connection refused") ||
            msg.contains("enetunreach") ||
            msg.contains("ehostunreach") ||
            msg.contains("einval")
    }

    override suspend fun runShell(command: String, timeoutMs: Long): Result<ShellResult> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    val mgr = manager()
                    if (!mgr.isConnected) {
                        connectedEndpoint = null
                        error("ADB is not connected.")
                    }
                    try {
                        withTimeout(timeoutMs) {
                            val wrapped = "$command 2>&1; echo \"${ShellResult.EXIT_CODE_MARKER}\$?\""
                            mgr.openStream("shell:$wrapped").use { stream ->
                                val buffer = ByteArray(8 * 1024)
                                val out = ByteArrayOutputStream()
                                stream.openInputStream().use { input ->
                                    while (true) {
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        if (n > 0) out.write(buffer, 0, n)
                                    }
                                }
                                ShellResult.parseMarkedOutput(command, out.toString(Charsets.UTF_8.name()))
                            }
                        }
                    } catch (ioe: IOException) {
                        if (!mgr.isConnected) {
                            connectedEndpoint = null
                        }
                        throw ioe
                    }
                }
            }
        }

    override suspend fun writeRemoteFile(
        inputStream: InputStream,
        remotePath: String,
        totalBytes: Long,
        onProgress: (Long) -> Unit,
    ): Result<Long> = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching {
                val mgr = manager()
                if (!mgr.isConnected) {
                    connectedEndpoint = null
                    error("ADB is not connected.")
                }
                val safePath = remotePath.replace("'", "")
                val parentDir = safePath.substringBeforeLast('/', "/data/local/tmp")
                // Use ADB exec: (8-bit binary clean, no PTY CRLF mangling)
                val execCmd = "exec:sh -c 'mkdir -p \"$parentDir\" && cat > \"$safePath\"'"
                var written = 0L
                mgr.openStream(execCmd).use { stream ->
                    stream.openOutputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = inputStream.read(buf)
                            if (read < 0) break
                            if (read > 0) {
                                out.write(buf, 0, read)
                                written += read
                                onProgress(written)
                            }
                        }
                        out.flush()
                    }
                }
                if (totalBytes > 0 && written != totalBytes) {
                    error("Incomplete transfer to $remotePath: wrote $written of $totalBytes bytes")
                }
                written
            }
        }
    }

    override suspend fun disconnect() {
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                connectedEndpoint = null
                runCatching { internalManager?.disconnect() }
            }
        }
    }

    private class InternalConnectionManager(
        private val key: PrivateKey,
        private val cert: Certificate,
    ) : AbsAdbConnectionManager() {
        init {
            setApi(Build.VERSION.SDK_INT)
            setTimeout(12, TimeUnit.SECONDS)
            setThrowOnUnauthorised(false)
        }

        override fun getPrivateKey(): PrivateKey = key
        override fun getCertificate(): Certificate = cert
        override fun getDeviceName(): String = "XiaomiToolChina"
    }

    companion object {
        private const val PREFS_NAME = "xiaomitool_adb_endpoints"
        private const val KEY_HAS_PAIRED = "has_paired"
        private const val KEY_LAST_HOST = "last_host"
        private const val KEY_LAST_CONNECT_PORT = "last_connect_port"
    }
}
