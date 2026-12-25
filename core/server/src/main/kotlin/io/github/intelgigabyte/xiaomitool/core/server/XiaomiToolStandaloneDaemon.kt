package io.github.intelgigabyte.xiaomitool.core.server

import android.os.Process
import androidx.annotation.Keep
import java.io.File

/**
 * Standalone `app_process` daemon (`uid=2000`) launched directly over Wireless ADB when Shizuku
 * is not used:
 * `CLASSPATH=$(pm path com.manhdung.xiaomitool | cut -d: -f2) app_process /system/bin ...XiaomiToolStandaloneDaemon`
 *
 * Keeps `MILLET_NO_RESTRICT_APP` intact against Xiaomi `PowerKeeper` overwrites in the background.
 */
@Keep
object XiaomiToolStandaloneDaemon {
    const val PID_FILE_PATH = "/data/local/tmp/xt_millet_daemon.pid"

    @Keep
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.contains("--stop")) {
            stopExistingDaemon()
            return
        }

        stopExistingDaemon()
        runCatching {
            val pidFile = File(PID_FILE_PATH)
            pidFile.parentFile?.mkdirs()
            pidFile.writeText(Process.myPid().toString())
        }

        val packages = args.filter { !it.startsWith("--") && it.contains('.') }
            .ifEmpty { XiaomiToolUserService.DEFAULT_PROTECTED_PACKAGES }

        while (true) {
            runCatching {
                MilletGuardRunner.enforceOnce(packages)
            }
            try {
                Thread.sleep(15_000L)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    private fun stopExistingDaemon() {
        runCatching {
            val pidFile = File(PID_FILE_PATH)
            if (pidFile.exists()) {
                val oldPid = pidFile.readText().trim().toIntOrNull()
                if (oldPid != null && oldPid > 1 && oldPid != Process.myPid()) {
                    Process.killProcess(oldPid)
                }
                pidFile.delete()
            }
        }
    }
}
