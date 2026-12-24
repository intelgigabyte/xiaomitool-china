package io.github.intelgigabyte.xiaomitool.core.diagnostics

import android.annotation.SuppressLint
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Safe read-only reader for public Android / MIUI / HyperOS system properties (`getprop`).
 * Uses `/system/bin/getprop` first so `targetSdk = 36` hidden-API restrictions never blank out
 * `ro.mi.os.version.name` or `ro.miui.region`, with `SystemProperties` reflection as a fallback.
 */
object SystemPropReader {
    private val roCache = ConcurrentHashMap<String, String>()
    private val validKeyRegex = Regex("""^[A-Za-z0-9._-]+$""")

    fun get(key: String, defaultValue: String = ""): String {
        if (!validKeyRegex.matches(key)) return defaultValue
        if (key.startsWith("ro.")) {
            roCache[key]?.let { cached ->
                return cached.ifEmpty { defaultValue }
            }
        }

        val fromProcess = readViaGetpropBinary(key)
        val resolved = if (fromProcess.isNotEmpty()) {
            fromProcess
        } else {
            readViaReflection(key)
        }

        if (key.startsWith("ro.") && resolved.isNotEmpty()) {
            roCache[key] = resolved
        }
        return resolved.ifEmpty { defaultValue }
    }

    fun readXiaomiOsVersion(): String {
        val hyperOs = get("ro.mi.os.version.name")
        if (hyperOs.isNotBlank()) return "HyperOS $hyperOs"
        val miui = get("ro.miui.ui.version.name")
        if (miui.isNotBlank()) return "MIUI $miui"
        return ""
    }

    private fun readViaGetpropBinary(key: String): String {
        return runCatching {
            val proc = ProcessBuilder("/system/bin/getprop", key)
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(1200, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@runCatching ""
            }
            if (proc.exitValue() != 0) return@runCatching ""
            proc.inputStream.bufferedReader().use { it.readText() }.trim()
        }.getOrDefault("")
    }

    @SuppressLint("PrivateApi")
    private fun readViaReflection(key: String): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String)?.trim().orEmpty()
        }.getOrDefault("")
    }
}
