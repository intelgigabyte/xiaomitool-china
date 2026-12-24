package io.github.intelgigabyte.xiaomitool.logging

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

enum class LogLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

data class LogEntry(
    val timestampUtc: String,
    val level: LogLevel,
    val tag: String,
    val message: String,
)

/**
 * In-memory ring buffer + file exporter with automatic sensitive-data redaction.
 */
@Singleton
class AppLogger @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val lock = Any()
    private val entries = ArrayDeque<LogEntry>(MAX_ENTRIES)

    fun log(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(
            timestampUtc = DateTimeFormatter.ISO_INSTANT.format(Instant.now()),
            level = level,
            tag = tag,
            message = redactSensitive(message),
        )
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(entry)
        }
    }

    fun snapshot(): List<LogEntry> = synchronized(lock) { entries.toList() }

    fun exportToFile(): Result<File> = runCatching {
        val logDir = File(context.filesDir, "logs").apply { mkdirs() }
        val file = File(logDir, "xiaomitool-diagnostics-${System.currentTimeMillis()}.log")
        val content = buildString {
            appendLine("# XiaomiTool China Diagnostics Log")
            snapshot().forEach { entry ->
                appendLine("${entry.timestampUtc} [${entry.level}] ${entry.tag}: ${entry.message}")
            }
        }
        file.writeText(content)
        file
    }

    companion object {
        private const val MAX_ENTRIES = 1000
        private val SENSITIVE_PATTERNS = listOf(
            Regex("""ghp_[A-Za-z0-9_]{10,}"""),
            Regex("""(password|token|secret|keypass|storepass)\s*[:=]\s*\S+""", RegexOption.IGNORE_CASE),
        )

        fun redactSensitive(raw: String): String {
            var sanitized = raw
            for (pattern in SENSITIVE_PATTERNS) {
                sanitized = pattern.replace(sanitized, "[REDACTED]")
            }
            return sanitized
        }
    }
}
