package io.github.intelgigabyte.xiaomitool.core.adb

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.intelgigabyte.xiaomitool.core.server.IXiaomiToolService
import io.github.intelgigabyte.xiaomitool.core.server.ShellServerConstants
import io.github.intelgigabyte.xiaomitool.core.server.XiaomiToolUserService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * First-class Shizuku (`https://github.com/RikkaApps/Shizuku`) integration bridge.
 *
 * Binds [XiaomiToolUserService] as a persistent `daemon(true)` Shizuku `UserService` running under
 * `uid=2000` (or `uid=0` on Sui), enabling:
 * - Instant zero-pairing `uid=2000` Binder shell execution when the user already runs Shizuku.
 * - Chunked binary file transfer over Binder for split-APK and microG installation.
 * - Background HyperOS China Millet/Greezer FCM Watchdog inside the `uid=2000` daemon process.
 */
@Singleton
class ShizukuPrivilegeBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val _status = MutableStateFlow<ShizukuStatus>(ShizukuStatus.NotInstalled)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    private val bindMutex = Mutex()

    @Volatile
    private var userService: IXiaomiToolService? = null

    @Volatile
    private var pendingBindDeferred: CompletableDeferred<IXiaomiToolService>? = null

    private val userServiceArgs: Shizuku.UserServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context.packageName, XiaomiToolUserService::class.java.name),
        )
            .daemon(true)
            .processNameSuffix(ShellServerConstants.USER_SERVICE_PROCESS_SUFFIX)
            .tag(ShellServerConstants.USER_SERVICE_TAG)
            .version(ShellServerConstants.PROTOCOL_VERSION)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                val proxy = IXiaomiToolService.Stub.asInterface(binder)
                userService = proxy
                val uid = runCatching { proxy.uid }.getOrDefault(ShellServerConstants.SHELL_UID)
                val guardOn = runCatching { proxy.isHyperOsFcmGuardEnabled }.getOrDefault(false)
                val repairs = runCatching { proxy.guardRepairCount }.getOrDefault(0)
                _status.value = ShizukuStatus.Bound(
                    uid = uid,
                    fcmGuardActive = guardOn,
                    guardRepairCount = repairs,
                )
                pendingBindDeferred?.complete(proxy)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            userService = null
            refreshStatus()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        userService = null
        refreshStatus()
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == SHIZUKU_PERMISSION_REQ_CODE) {
                refreshStatus()
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    onPermissionGrantedCallback?.invoke()
                }
            }
        }

    @Volatile
    var onPermissionGrantedCallback: (() -> Unit)? = null

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
        refreshStatus()
    }

    val isBound: Boolean
        get() = userService?.asBinder()?.pingBinder() == true

    fun refreshStatus(): ShizukuStatus {
        val currentService = userService
        if (currentService != null && currentService.asBinder().pingBinder()) {
            val bound = ShizukuStatus.Bound(
                uid = runCatching { currentService.uid }.getOrDefault(ShellServerConstants.SHELL_UID),
                fcmGuardActive = runCatching { currentService.isHyperOsFcmGuardEnabled }.getOrDefault(false),
                guardRepairCount = runCatching { currentService.guardRepairCount }.getOrDefault(0),
            )
            _status.value = bound
            return bound
        }

        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            val next = if (isShizukuAppInstalled()) {
                ShizukuStatus.InstalledNotRunning
            } else {
                ShizukuStatus.NotInstalled
            }
            _status.value = next
            return next
        }

        val preV11 = runCatching { Shizuku.isPreV11() }.getOrDefault(true)
        if (preV11) {
            _status.value = ShizukuStatus.InstalledNotRunning
            return _status.value
        }

        val permGranted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

        val resolved = if (permGranted) {
            val uid = runCatching { Shizuku.getUid() }.getOrDefault(ShellServerConstants.SHELL_UID)
            ShizukuStatus.ReadyToBind(uid)
        } else {
            ShizukuStatus.PermissionRequired
        }
        _status.value = resolved
        return resolved
    }

    fun requestShizukuPermission(): Result<Unit> = runCatching {
        check(Shizuku.pingBinder()) {
            "Shizuku service is not running. Open the Shizuku app and start it via Wireless Debugging first."
        }
        check(!Shizuku.isPreV11()) { "Shizuku v11+ is required." }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(SHIZUKU_PERMISSION_REQ_CODE)
        }
    }

    suspend fun bindPrivilegeService(timeoutMs: Long = 8_000L): Result<ShizukuStatus.Bound> =
        withContext(Dispatchers.IO) {
            bindMutex.withLock {
                runCatching {
                    val existing = userService
                    if (existing != null && existing.asBinder().pingBinder()) {
                        return@runCatching refreshStatus() as ShizukuStatus.Bound
                    }
                    check(Shizuku.pingBinder()) {
                        "Shizuku is not running. Open Shizuku and start the service first."
                    }
                    check(Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                        "Shizuku permission has not been granted yet."
                    }

                    val deferred = CompletableDeferred<IXiaomiToolService>()
                    pendingBindDeferred = deferred
                    withContext(Dispatchers.Main) {
                        Shizuku.bindUserService(userServiceArgs, serviceConnection)
                    }

                    val boundProxy = try {
                        withTimeout(timeoutMs) { deferred.await() }
                    } finally {
                        pendingBindDeferred = null
                    }

                    val uid = boundProxy.uid
                    val guardOn = boundProxy.isHyperOsFcmGuardEnabled
                    val repairs = boundProxy.guardRepairCount
                    ShizukuStatus.Bound(
                        uid = uid,
                        fcmGuardActive = guardOn,
                        guardRepairCount = repairs,
                    ).also { _status.value = it }
                }
            }
        }

    suspend fun runShellViaShizuku(command: String, timeoutMs: Long = 30_000L): Result<ShellResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val svc = ensureService()
                val raw = withTimeout(timeoutMs) {
                    svc.executeCommand(command)
                }
                ShellResult.parseMarkedOutput(command, raw)
            }
        }

    suspend fun writeRemoteFileViaShizuku(
        inputStream: InputStream,
        remotePath: String,
        totalBytes: Long = -1L,
        onProgress: (Long) -> Unit = {},
    ): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = ensureService()
            val buf = ByteArray(BINDER_FILE_CHUNK_BYTES)
            var written = 0L
            var firstChunk = true

            while (true) {
                val n = inputStream.read(buf)
                if (n < 0) break
                if (n == 0) continue
                val slice = if (n == buf.size) buf else buf.copyOf(n)
                svc.writeFileChunk(remotePath, slice, !firstChunk)
                firstChunk = false
                written += n
                onProgress(written)
            }

            if (firstChunk) {
                svc.writeFileChunk(remotePath, ByteArray(0), false)
            }
            if (totalBytes > 0 && written != totalBytes) {
                error("Incomplete Shizuku file transfer to $remotePath ($written / $totalBytes bytes)")
            }
            written
        }
    }

    suspend fun setHyperOsFcmGuard(
        enabled: Boolean,
        packages: List<String> = XiaomiToolUserService.DEFAULT_PROTECTED_PACKAGES,
    ): Result<ShizukuStatus.Bound> = withContext(Dispatchers.IO) {
        runCatching {
            val svc = ensureService()
            svc.setHyperOsFcmGuardEnabled(enabled, packages.toTypedArray())
            refreshStatus() as ShizukuStatus.Bound
        }
    }

    suspend fun unbindService(stopDaemon: Boolean = false) {
        withContext(Dispatchers.Main) {
            runCatching {
                Shizuku.unbindUserService(userServiceArgs, serviceConnection, stopDaemon)
            }
        }
        userService = null
        refreshStatus()
    }

    private suspend fun ensureService(): IXiaomiToolService {
        val current = userService
        if (current != null && current.asBinder().pingBinder()) return current
        bindPrivilegeService().getOrThrow()
        return userService ?: error("Shizuku UserService failed to bind.")
    }

    private fun isShizukuAppInstalled(): Boolean {
        return runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(SHIZUKU_MANAGER_PKG, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(SHIZUKU_MANAGER_PKG, 0)
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        const val SHIZUKU_MANAGER_PKG = "moe.shizuku.privileged.api"
        const val SHIZUKU_DOWNLOAD_URL = "https://github.com/RikkaApps/Shizuku/releases/latest"
        private const val SHIZUKU_PERMISSION_REQ_CODE = 5101
        private const val BINDER_FILE_CHUNK_BYTES = 128 * 1024
    }
}
