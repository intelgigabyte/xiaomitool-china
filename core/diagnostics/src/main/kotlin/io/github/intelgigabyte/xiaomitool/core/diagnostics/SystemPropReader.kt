package io.github.intelgigabyte.xiaomitool.core.diagnostics

import android.annotation.SuppressLint

/**
 * Safe read-only reader for public Android / MIUI / HyperOS system properties (`getprop`).
 */
object SystemPropReader {
    @SuppressLint("PrivateApi")
    fun get(key: String, defaultValue: String = ""): String {
        return runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, defaultValue) as? String)?.trim().orEmpty()
        }.getOrDefault(defaultValue)
    }

    fun readXiaomiOsVersion(): String {
        val hyperOs = get("ro.mi.os.version.name")
        if (hyperOs.isNotBlank()) return "HyperOS $hyperOs"
        val miui = get("ro.miui.ui.version.name")
        if (miui.isNotBlank()) return "MIUI $miui"
        return ""
    }
}
