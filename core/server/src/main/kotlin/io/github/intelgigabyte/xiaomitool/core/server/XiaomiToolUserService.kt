package io.github.intelgigabyte.xiaomitool.core.server

import android.content.Context
import android.os.Process
import androidx.annotation.Keep
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/**
 * Real privileged `uid=2000` (or `uid=0` on Sui) Binder service launched via Shizuku `UserService`.
 *
 * Capabilities:
 * 1. Low-latency shell command execution with exit-code framing (no loopback TCP socket needed).
 * 2. Direct binary file chunk writing into `/data/local/tmp` for split-APK and microG installations.
 * 3. Persistent HyperOS China Millet/Greezer Watchdog: monitors `Settings.System` `MILLET_NO_RESTRICT_APP`
 *    and immediately restores GMS, Play Store, microG, Google Maps, and Android Auto whenever Xiaomi's
 *    `PowerKeeper` overwrites the exemption list, while keeping `dumpsys greezer IM GMS disable` active.
 */
@Keep
class XiaomiToolUserService : IXiaomiToolService.Stub {

    private val guardActive = AtomicBoolean(false)
    private val repairCounter = AtomicInteger(0)

    @Volatile
    private var watchedPackages: List<String> = DEFAULT_PROTECTED_PACKAGES

    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "XiaomiToolMilletGuard").apply { isDaemon = true }
    }

    @Volatile
    private var guardFuture: ScheduledFuture<*>? = null

    @Keep
    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        stopWatchdog()
        scheduler.shutdownNow()
        exitProcess(0)
    }

    override fun getVersion(): Int = ShellServerConstants.PROTOCOL_VERSION

    override fun getUid(): Int = Process.myUid()

    override fun executeCommand(command: String?): String {
        val cmd = command?.trim().orEmpty()
        if (cmd.isEmpty()) return "${EXIT_CODE_MARKER}0"

        return try {
            val wrapped = "$cmd 2>&1; echo \"$EXIT_CODE_MARKER\$?\""
            val proc = ProcessBuilder("sh", "-c", wrapped)
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            proc.waitFor(45, TimeUnit.SECONDS)
            output
        } catch (t: Throwable) {
            "ExecutionException: ${t.message}\n${EXIT_CODE_MARKER}-1"
        }
    }

    override fun writeFileChunk(remotePath: String?, data: ByteArray?, append: Boolean): Long {
        val path = remotePath?.trim().orEmpty()
        require(path.startsWith("/data/local/tmp/")) {
            "Refusing to write outside /data/local/tmp: $path"
        }
        val bytes = data ?: ByteArray(0)
        val target = File(path)
        target.parentFile?.mkdirs()
        FileOutputStream(target, append).use { fos ->
            if (bytes.isNotEmpty()) {
                fos.write(bytes)
            }
            fos.flush()
        }
        return target.length()
    }

    override fun setHyperOsFcmGuardEnabled(enabled: Boolean, protectedPackages: Array<out String>?) {
        val cleaned = protectedPackages
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && VALID_PKG_REGEX.matches(it) }
            .orEmpty()
        if (cleaned.isNotEmpty()) {
            watchedPackages = cleaned
        }

        if (enabled) {
            guardActive.set(true)
            startWatchdog()
        } else {
            stopWatchdog()
        }
    }

    override fun isHyperOsFcmGuardEnabled(): Boolean = guardActive.get()

    override fun getGuardRepairCount(): Int = repairCounter.get()

    @Synchronized
    private fun startWatchdog() {
        guardFuture?.cancel(false)
        // Run an immediate enforcement pass + periodic check every 15 seconds
        guardFuture = scheduler.scheduleWithFixedDelay(
            { runCatching { enforceMilletAndGreezerOnce() } },
            0L,
            15L,
            TimeUnit.SECONDS,
        )
    }

    @Synchronized
    private fun stopWatchdog() {
        guardActive.set(false)
        guardFuture?.cancel(false)
        guardFuture = null
    }

    private fun enforceMilletAndGreezerOnce() {
        if (!guardActive.get()) return

        val rawCurrent = runRawShell("settings get system MILLET_NO_RESTRICT_APP").trim()
        val existingItems = if (rawCurrent.isEmpty() || rawCurrent.equals("null", ignoreCase = true)) {
            emptyList()
        } else {
            rawCurrent.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        }

        val merged = LinkedHashSet<String>(existingItems)
        var missingAny = false
        for (pkg in watchedPackages) {
            if (!merged.contains(pkg)) {
                merged.add(pkg)
                missingAny = true
            }
        }

        if (missingAny) {
            val joined = merged.joinToString(",")
            runRawShell("settings put system MILLET_NO_RESTRICT_APP '$joined'")
            repairCounter.incrementAndGet()
        }

        // Check if Xiaomi Greezer re-enabled its China GMS freeze limiter
        val greezerDump = runRawShell("dumpsys greezer")
        if (greezerDump.contains("mGmsLimitEnabled=true", ignoreCase = true) ||
            greezerDump.contains("mGmsLimitEnabled = true", ignoreCase = true)
        ) {
            runRawShell("dumpsys greezer IM GMS disable")
            repairCounter.incrementAndGet()
        }
    }

    private fun runRawShell(cmd: String): String {
        return try {
            val proc = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val text = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            proc.waitFor(10, TimeUnit.SECONDS)
            text
        } catch (_: Throwable) {
            ""
        }
    }

    companion object {
        private const val EXIT_CODE_MARKER = "__XT_EC__:"
        private val VALID_PKG_REGEX = Regex("""^[A-Za-z0-9._]+$""")

        val DEFAULT_PROTECTED_PACKAGES = listOf(
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.google.android.projection.gearhead",
            "com.google.android.apps.maps",
            "org.microg.gms",
        )
    }
}
