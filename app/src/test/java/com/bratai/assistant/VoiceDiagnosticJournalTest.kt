package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDiagnosticJournalTest {
    @Test
    fun recordsElapsedTimeAndBoundsTheJournal() {
        var wall = 1_000L
        var mono = 5_000_000L
        val journal = VoiceDiagnosticJournal(
            sessionId = "test-session",
            maxEvents = 2,
            wallClockMs = { wall++ },
            monotonicNanos = { mono.also { mono += 2_000_000L } }
        )

        journal.record(VoiceDiagnosticLevel.INFO, "RUNTIME", "LOAD_START", "Started")
        journal.record(VoiceDiagnosticLevel.WARNING, "RUNTIME", "LOAD_WARN", "Slow")
        journal.record(VoiceDiagnosticLevel.ERROR, "RUNTIME", "LOAD_FAIL", "Failed")

        val events = journal.snapshot()
        assertEquals(2, events.size)
        assertEquals("LOAD_WARN", events[0].event)
        assertEquals("LOAD_FAIL", events[1].event)
        assertTrue(events.all { it.sessionId == "test-session" })
        assertTrue(events.last().elapsedMs >= events.first().elapsedMs)
        assertEquals(2L, events[0].sequence)
        assertEquals(3L, events[1].sequence)
        assertTrue(events.last().elapsedNanos >= events.first().elapsedNanos)
        assertTrue(events.all { it.threadName.isNotBlank() })
        assertEquals(3, events.last().schemaVersion)
        assertEquals(1L, events.last().droppedEventsTotal)
    }

    @Test
    fun exportsEscapedJsonLinesAndCorrelatedNanosecondTiming() {
        val journal = VoiceDiagnosticJournal(sessionId = "s")
        journal.recordDuration(
            level = VoiceDiagnosticLevel.INFO,
            component = "PURE_TALKER",
            event = "TALKER_STEP_COMPLETED",
            message = "line 1\n\"line 2\"",
            durationNanos = 123_456_789L,
            attributes = mapOf("path" to "a\\b"),
            traceId = "trace-1",
            spanId = "span-2",
            parentSpanId = "span-1",
            outcome = "SUCCESS",
            source = "pure_native",
            nativeThreadId = 42L
        )

        val event = journal.snapshot().single()
        assertEquals(123_456_789L, event.durationNanos)
        assertEquals("trace-1", event.traceId)
        assertEquals("span-2", event.spanId)
        assertEquals("span-1", event.parentSpanId)
        assertEquals("pure_native", event.source)
        assertEquals(42L, event.nativeThreadId)

        val json = journal.toJsonLines()
        assertTrue(json.contains("\\n"))
        assertTrue(json.contains("\\\"line 2\\\""))
        assertTrue(json.contains("a\\\\b"))
        assertTrue(json.contains("\"schemaVersion\":3"))
        assertTrue(json.contains("\"elapsedNanos\":"))
        assertTrue(json.contains("\"durationNanos\":123456789"))
        assertTrue(json.contains("\"traceId\":\"trace-1\""))
        assertTrue(json.contains("\"nativeThreadId\":42"))
        assertEquals(1, json.lines().size)
    }

    @Test
    fun rejectsBlankCorrelationAndNegativeDurations() {
        val journal = VoiceDiagnosticJournal(sessionId = "s")
        val blankComponent = runCatching {
            journal.record(VoiceDiagnosticLevel.INFO, " ", "EVENT", "message")
        }
        val blankSpan = runCatching {
            journal.record(VoiceDiagnosticLevel.INFO, "PURE", "EVENT", "message", spanId = " ")
        }
        val negativeDuration = runCatching {
            journal.recordDuration(
                VoiceDiagnosticLevel.INFO, "PURE", "EVENT", "message", -1L
            )
        }
        assertFalse(blankComponent.isSuccess)
        assertFalse(blankSpan.isSuccess)
        assertFalse(negativeDuration.isSuccess)
        assertTrue(journal.snapshot().isEmpty())
    }
}
