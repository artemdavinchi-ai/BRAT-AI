package com.bratai.assistant

import java.util.UUID

enum class VoiceDiagnosticLevel { DEBUG, INFO, WARNING, ERROR }

data class VoiceDiagnosticEvent(
    val sessionId: String,
    val timestampEpochMs: Long,
    val elapsedMs: Long,
    val level: VoiceDiagnosticLevel,
    val component: String,
    val event: String,
    val message: String,
    val attributes: Map<String, String>
)

/**
 * Bounded, thread-safe event journal shared by Voice System diagnostic tools.
 * Events are retained in memory for the active session and can be exported as JSONL.
 */
class VoiceDiagnosticJournal(
    val sessionId: String = UUID.randomUUID().toString(),
    private val maxEvents: Int = 100000,
    private val wallClockMs: () -> Long = System::currentTimeMillis,
    private val monotonicNanos: () -> Long = System::nanoTime
) {
    private val lock = Any()
    private val startedAtNanos = monotonicNanos()
    private val events = ArrayDeque<VoiceDiagnosticEvent>()

    init {
        require(maxEvents > 0) { "Diagnostic journal capacity must be positive" }
    }

    fun record(
        level: VoiceDiagnosticLevel,
        component: String,
        event: String,
        message: String,
        attributes: Map<String, String> = emptyMap()
    ): VoiceDiagnosticEvent {
        require(component.isNotBlank()) { "Diagnostic component must not be blank" }
        require(event.isNotBlank()) { "Diagnostic event must not be blank" }
        val item = VoiceDiagnosticEvent(
            sessionId = sessionId,
            timestampEpochMs = wallClockMs(),
            elapsedMs = ((monotonicNanos() - startedAtNanos).coerceAtLeast(0L) / 1_000_000L),
            level = level,
            component = component,
            event = event,
            message = message,
            attributes = attributes.toMap()
        )
        synchronized(lock) {
            events.addLast(item)
            while (events.size > maxEvents) events.removeFirst()
        }
        return item
    }

    fun snapshot(): List<VoiceDiagnosticEvent> = synchronized(lock) { events.toList() }

    fun toJsonLines(): String = snapshot().joinToString("\n") { item ->
        val attrs = item.attributes.entries.joinToString(",") { (key, value) ->
            "${jsonString(key)}:${jsonString(value)}"
        }
        """{"sessionId":${jsonString(item.sessionId)},"timestampEpochMs":${item.timestampEpochMs},"elapsedMs":${item.elapsedMs},"level":${jsonString(item.level.name)},"component":${jsonString(item.component)},"event":${jsonString(item.event)},"message":${jsonString(item.message)},"attributes":{$attrs}}"""
    }

    private fun jsonString(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }
}
