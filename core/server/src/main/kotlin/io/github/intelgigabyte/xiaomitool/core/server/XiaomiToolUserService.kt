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
        guardFuture = scheduler.scheduleWithFixedDelay(
            {
                if (guardActive.get() && MilletGuardRunner.enforceOnce(watchedPackages)) {
                    repairCounter.incrementAndGet()
                }
            },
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

    companion object {
        private const val EXIT_CODE_MARKER = "__XT_EC__:"
        private val VALID_PKG_REGEX = Regex("""^[A-Za-z0-9._]+$""")

        val DEFAULT_PROTECTED_PACKAGES = listOf(
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.android.vending",
            "com.google.android.projection.gearhead",
            "com.google.android.apps.maps",
            "app.revanced.android.gms",
            "org.microg.gms",
        )
    }
}

/**
 * Shared `uid=2000` HyperOS China Millet / Greezer anti-freeze enforcer used by both
 * [XiaomiToolUserService] (Shizuku) and [XiaomiToolStandaloneDaemon] (Wireless ADB `app_process`).
 */
internal object MilletGuardRunner {

    fun enforceOnce(watchedPackages: List<String>): Boolean {
        var repaired = false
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
            repaired = true
        }

        // Only disable Greezer GMS limit if Greezer actually exposes mGmsLimitEnabled=true on this ROM
        val greezerDump = runRawShell("dumpsys greezer")
        if (greezerDump.contains("mGmsLimitEnabled=true", ignoreCase = true) ||
            greezerDump.contains("mGmsLimitEnabled = true", ignoreCase = true)
        ) {
            runRawShell("dumpsys greezer IM GMS disable")
            repaired = true
        }

        // Self-heal Android Auto USB AOA entry point (`FirstActivityImpl`) if GMS/Play update re-disables it
        val aaPath = runRawShell("pm path com.google.android.projection.gearhead")
        if (aaPath.contains("package:")) {
            val usbHandler = runRawShell(
                "cmd package query-activities --brief -a android.hardware.usb.action.USB_ACCESSORY_ATTACHED",
            )
            if (!usbHandler.contains("com.google.android.projection.gearhead/", ignoreCase = true)) {
                runRawShell(
                    "pm enable --user 0 com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.FirstActivityImpl; " +
                        "pm enable --user 0 com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiver; " +
                        "pm enable --user 0 com.google.android.projection.gearhead/com.google.android.apps.auto.carservice.gmscorecompat.CarUsbReceiverTPlus; " +
                        "cmd appops set com.google.android.projection.gearhead 10021 allow",
                )
                repaired = true
            }
        }
        return repaired
    }

    fun runRawShell(cmd: String): String {
        return try {
            val proc = ProcessBuilder("sh", "-c", cmd)
                .redirectErrorStream(true)
                .start()
            val text = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            proc.waitFor(8, TimeUnit.SECONDS)
            text
        } catch (_: Throwable) {
            ""
        }
    }
}
