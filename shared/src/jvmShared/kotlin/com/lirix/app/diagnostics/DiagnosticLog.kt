package com.lirix.app.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class DiagnosticLevel { WARN, ERROR }

data class DiagnosticEntry(
    val timestampMs: Long,
    val level: DiagnosticLevel,
    val tag: String,
    val message: String,
    val errorSummary: String? = null,
    val stackSummary: String? = null
)

data class DiagnosticEnvironment(
    val platform: String,
    val appVersion: String,
    val osVersion: String,
    val locale: String
)

/**
 * Bounded, in-memory ring buffer for local diagnostics (ROADMAP B7).
 * Never sends data automatically and redacts every entry via [DiagnosticRedactor] on ingress.
 */
class DiagnosticBuffer(
    val maxEntries: Int = DEFAULT_CAPACITY,
    private val clock: () -> Long = System::currentTimeMillis
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val entries = ArrayDeque<DiagnosticEntry>(minOf(maxEntries, 256))
    private val _count = MutableStateFlow(0)
    val countFlow: StateFlow<Int> = _count.asStateFlow()

    @Synchronized
    fun record(
        level: DiagnosticLevel,
        tag: String,
        message: String,
        throwable: Throwable? = null
    ) {
        val cleanTag = DiagnosticRedactor.redactTag(tag)
        val cleanMessage = DiagnosticRedactor.redact(message)
        val (errorSummary, stackSummary) = throwable?.let(DiagnosticRedactor::summarizeThrowable) ?: (null to null)
        if (cleanMessage.isBlank() && errorSummary == null) return
        if (entries.size >= maxEntries) {
            entries.removeFirst()
        }
        entries.addLast(
            DiagnosticEntry(
                timestampMs = clock(),
                level = level,
                tag = cleanTag,
                message = cleanMessage,
                errorSummary = errorSummary,
                stackSummary = stackSummary
            )
        )
        _count.value = entries.size
    }

    @Synchronized
    fun snapshot(): List<DiagnosticEntry> = entries.toList()

    @Synchronized
    fun count(): Int = entries.size

    @Synchronized
    fun clear() {
        entries.clear()
        _count.value = 0
    }

    fun formatReport(
        environment: DiagnosticEnvironment,
        generatedAtMs: Long = clock()
    ): String {
        val items = snapshot()
        return buildString {
            appendLine("Lirix Diagnostic Report (local, no automatic telemetry)")
            appendLine("Generated: ${formatUtc(generatedAtMs)}")
            appendLine("Platform: ${DiagnosticRedactor.redact(environment.platform, 64)}")
            appendLine("App version: ${DiagnosticRedactor.redact(environment.appVersion, 64)}")
            appendLine("OS: ${DiagnosticRedactor.redact(environment.osVersion, 80)}")
            appendLine("Locale: ${DiagnosticRedactor.redact(environment.locale, 32)}")
            appendLine("Privacy: lyrics, track titles/artists, URL queries, tokens and local user paths are redacted.")
            appendLine("Entries: ${items.size} / $maxEntries")
            appendLine("---")
            if (items.isEmpty()) {
                appendLine("No warnings or errors recorded in this session.")
            } else {
                for (entry in items) {
                    append('[')
                    append(formatUtc(entry.timestampMs))
                    append("] [")
                    append(entry.level.name)
                    append("] [")
                    append(entry.tag)
                    append("] ")
                    appendLine(entry.message.ifBlank { "(no message)" })
                    entry.errorSummary?.let { appendLine("  error: $it") }
                    entry.stackSummary?.let { appendLine("  trace: $it") }
                }
            }
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 200
        private val UTC_FORMAT: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT

        internal fun formatUtc(timestampMs: Long): String =
            UTC_FORMAT.format(Instant.ofEpochMilli(timestampMs).atOffset(ZoneOffset.UTC))
    }
}

/** Process-wide local diagnostic ring buffer shared by Android and Desktop. */
object DiagnosticLog {
    private val buffer = DiagnosticBuffer(DiagnosticBuffer.DEFAULT_CAPACITY)

    val countFlow: StateFlow<Int> get() = buffer.countFlow

    fun record(
        level: DiagnosticLevel,
        tag: String,
        message: String,
        throwable: Throwable? = null
    ) = buffer.record(level, tag, message, throwable)

    fun snapshot(): List<DiagnosticEntry> = buffer.snapshot()
    fun count(): Int = buffer.count()
    fun clear() = buffer.clear()

    fun formatReport(environment: DiagnosticEnvironment): String =
        buffer.formatReport(environment)
}
