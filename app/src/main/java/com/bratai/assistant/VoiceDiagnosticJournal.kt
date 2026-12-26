package com.bratai.assistant

import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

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
    val schemaVersion: Int = 2,
    val droppedEventsTotal: Long = 0L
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
    @Volatile var fullDetailEnabled: Boolean = true
        private set
    private val lock = Any()
    private val recordCalls = AtomicLong(0L)
    private val recordTimeNs = AtomicLong(0L)
    private val suppressedDebugEvents = AtomicLong(0L)

    fun setFullDetailEnabled(enabled: Boolean) { fullDetailEnabled = enabled }

    fun diagnosticMetrics(): Map<String, Long> = mapOf(
        "recordCalls" to recordCalls.get(),
        "recordTimeNs" to recordTimeNs.get(),
        "suppressedDebugEvents" to suppressedDebugEvents.get(),
        "retainedEvents" to synchronized(lock) { events.size.toLong() },
        "droppedEvents" to synchronized(lock) { droppedEventsTotal }
    )
    private val startedAtNanos = monotonicNanos()
    private val events = ArrayDeque<VoiceDiagnosticEvent>()
    private var nextSequence = 1L
    private var droppedEventsTotal = 0L

    init {
        require(maxEvents > 0) { "Diagnostic journal capacity must be positive" }
    }

    fun record(
        level: VoiceDiagnosticLevel,
        component: String,
        event: String,
        message: String,
        attributes: Map<String, String> = emptyMap()
    ): VoiceDiagnosticEvent? {
        val instrumentationStartedNs = System.nanoTime()
        if (!fullDetailEnabled && level == VoiceDiagnosticLevel.DEBUG) {
            suppressedDebugEvents.incrementAndGet()
            recordCalls.incrementAndGet()
            recordTimeNs.addAndGet(System.nanoTime() - instrumentationStartedNs)
            return null
        }
        require(component.isNotBlank()) { "Diagnostic component must not be blank" }
        require(event.isNotBlank()) { "Diagnostic event must not be blank" }
        return try { synchronized(lock) {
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
                attributes = attributes.toMap(),
                sequence = nextSequence++,
                elapsedNanos = elapsedNanos,
                threadName = Thread.currentThread().name,
                schemaVersion = 2,
                droppedEventsTotal = droppedEventsTotal
            )
            events.addLast(item)
            while (events.size > maxEvents) events.removeFirst()
            item
        } } finally {
            recordCalls.incrementAndGet()
            recordTimeNs.addAndGet(System.nanoTime() - instrumentationStartedNs)
        }
    }

    fun snapshot(): List<VoiceDiagnosticEvent> = synchronized(lock) { events.toList() }

    fun toJsonLines(): String = snapshot().joinToString("\n") { item ->
        val attrs = item.attributes.entries.joinToString(",") { (key, value) ->
            "${jsonString(key)}:${jsonString(value)}"
        }
        """{"schemaVersion":${item.schemaVersion},"sequence":${item.sequence},"sessionId":${jsonString(item.sessionId)},"timestampEpochMs":${item.timestampEpochMs},"elapsedMs":${item.elapsedMs},"elapsedNanos":${item.elapsedNanos},"threadName":${jsonString(item.threadName)},"droppedEventsTotal":${item.droppedEventsTotal},"level":${jsonString(item.level.name)},"component":${jsonString(item.component)},"event":${jsonString(item.event)},"message":${jsonString(item.message)},"attributes":{$attrs}}"""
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
