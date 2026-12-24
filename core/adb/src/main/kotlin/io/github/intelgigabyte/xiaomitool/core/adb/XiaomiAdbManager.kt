package io.github.intelgigabyte.xiaomitool.core.adb

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.PrivateKey
import java.security.cert.Certificate
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete on-device ADB TLSv1.3 / SPAKE2 client backed by libadb-android + Conscrypt.
 */
@Singleton
class XiaomiAdbManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keyManager: AdbKeyManager,
) : AdbClient {

    private val ioMutex = Mutex()

    @Volatile
    private var internalManager: InternalConnectionManager? = null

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

    override suspend fun pair(host: String, port: Int, pairingCode: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    val cleanCode = pairingCode.filter { it.isDigit() }
                    require(cleanCode.length == 6) { "Pairing code must be 6 digits." }
                    require(port in 1..65535) { "Invalid pairing port: $port" }
                    val ok = manager().pair(host, port, cleanCode)
                    if (!ok) {
                        error("ADB pairing was rejected by device (check 6-digit code and port $port).")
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
                        return@runCatching mgr.hostAddress to 0
                    }
                    val connected = mgr.autoConnect(context, timeoutMs)
                    if (!connected || !mgr.isConnected) {
                        error("Could not auto-discover Wireless Debugging. Ensure Wireless debugging is ON and device is on Wi-Fi.")
                    }
                    mgr.hostAddress to 0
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
                    val ok = mgr.connect(host, port)
                    if (!ok || !mgr.isConnected) {
                        error("Failed to connect to ADB at $host:$port. Pair this device first.")
                    }
                }
            }
        }

    override suspend fun runShell(command: String, timeoutMs: Long): Result<ShellResult> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                runCatching {
                    val mgr = manager()
                    if (!mgr.isConnected) {
                        error("ADB is not connected.")
                    }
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
            setTimeout(15, TimeUnit.SECONDS)
            setThrowOnUnauthorised(true)
        }

        override fun getPrivateKey(): PrivateKey = key
        override fun getCertificate(): Certificate = cert
        override fun getDeviceName(): String = "XiaomiToolChina"
    }
}
