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
    val attributes: Map<String, String>,
    val sequence: Long = 0L,
    val elapsedNanos: Long = 0L,
    val threadName: String = "",
    val schemaVersion: Int = 3,
    val droppedEventsTotal: Long = 0L,
    val traceId: String? = null,
    val spanId: String? = null,
    val parentSpanId: String? = null,
    val durationNanos: Long? = null,
    val outcome: String? = null,
    val source: String? = null,
    val nativeThreadId: Long? = null
)

/**
 * Bounded, thread-safe event journal shared by Voice System diagnostics.
 *
 * Timing uses monotonic nanoseconds. Wall-clock timestamps are retained only
 * for human correlation. Events are exported as deterministic JSONL after a
 * run; record() never performs disk I/O.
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
    private var nextSequence = 1L
    private var droppedEventsTotal = 0L

    init {
        require(sessionId.isNotBlank()) { "Diagnostic session ID must not be blank" }
        require(maxEvents > 0) { "Diagnostic journal capacity must be positive" }
    }

    fun record(
        level: VoiceDiagnosticLevel,
        component: String,
        event: String,
        message: String,
        attributes: Map<String, String> = emptyMap(),
        traceId: String? = null,
        spanId: String? = null,
        parentSpanId: String? = null,
        durationNanos: Long? = null,
        outcome: String? = null,
        source: String? = null,
        nativeThreadId: Long? = null
    ): VoiceDiagnosticEvent {
        require(component.isNotBlank()) { "Diagnostic component must not be blank" }
        require(event.isNotBlank()) { "Diagnostic event must not be blank" }
        require(durationNanos == null || durationNanos >= 0L) {
            "Diagnostic duration must not be negative"
        }
        require(traceId == null || traceId.isNotBlank()) { "Diagnostic trace ID must not be blank" }
        require(spanId == null || spanId.isNotBlank()) { "Diagnostic span ID must not be blank" }
        require(parentSpanId == null || parentSpanId.isNotBlank()) {
            "Diagnostic parent span ID must not be blank"
        }
        require(outcome == null || outcome.isNotBlank()) { "Diagnostic outcome must not be blank" }
        require(source == null || source.isNotBlank()) { "Diagnostic source must not be blank" }

        return synchronized(lock) {
            val elapsedNanos = (monotonicNanos() - startedAtNanos).coerceAtLeast(0L)
            val willDropOldest = events.size >= maxEvents
            if (willDropOldest) droppedEventsTotal++
            val item = VoiceDiagnosticEvent(
                sessionId = sessionId,
                timestampEpochMs = wallClockMs(),
                elapsedMs = elapsedNanos / 1_000_000L,
                level = level,
                component = component,
                event = event,
                message = message,
                attributes = attributes.toSortedMap(),
                sequence = nextSequence++,
                elapsedNanos = elapsedNanos,
                threadName = Thread.currentThread().name,
                schemaVersion = 3,
                droppedEventsTotal = droppedEventsTotal,
                traceId = traceId,
                spanId = spanId,
                parentSpanId = parentSpanId,
                durationNanos = durationNanos,
                outcome = outcome,
                source = source,
                nativeThreadId = nativeThreadId
            )
            events.addLast(item)
            while (events.size > maxEvents) events.removeFirst()
            item
        }
    }

    /** Records a completed measured stage without rounding its duration to milliseconds. */
    fun recordDuration(
        level: VoiceDiagnosticLevel,
        component: String,
        event: String,
        message: String,
        durationNanos: Long,
        attributes: Map<String, String> = emptyMap(),
        traceId: String? = null,
        spanId: String? = null,
        parentSpanId: String? = null,
        outcome: String = "SUCCESS",
        source: String? = null,
        nativeThreadId: Long? = null
    ): VoiceDiagnosticEvent = record(
        level = level,
        component = component,
        event = event,
        message = message,
        attributes = attributes,
        traceId = traceId,
        spanId = spanId,
        parentSpanId = parentSpanId,
        durationNanos = durationNanos,
        outcome = outcome,
        source = source,
        nativeThreadId = nativeThreadId
    )

    fun snapshot(): List<VoiceDiagnosticEvent> = synchronized(lock) { events.toList() }

    fun toJsonLines(): String = snapshot().joinToString("\n") { item ->
        val attrs = item.attributes.entries.joinToString(",") { (key, value) ->
            "${jsonString(key)}:${jsonString(value)}"
        }
        """{"schemaVersion":${item.schemaVersion},"sequence":${item.sequence},"sessionId":${jsonString(item.sessionId)},"timestampEpochMs":${item.timestampEpochMs},"elapsedMs":${item.elapsedMs},"elapsedNanos":${item.elapsedNanos},"durationNanos":${item.durationNanos ?: "null"},"threadName":${jsonString(item.threadName)},"nativeThreadId":${item.nativeThreadId ?: "null"},"droppedEventsTotal":${item.droppedEventsTotal},"level":${jsonString(item.level.name)},"component":${jsonString(item.component)},"event":${jsonString(item.event)},"message":${jsonString(item.message)},"traceId":${jsonNullable(item.traceId)},"spanId":${jsonNullable(item.spanId)},"parentSpanId":${jsonNullable(item.parentSpanId)},"outcome":${jsonNullable(item.outcome)},"source":${jsonNullable(item.source)},"attributes":{$attrs}}"""
    }

    private fun jsonNullable(value: String?): String = value?.let(::jsonString) ?: "null"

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
