package com.bratai.assistant

import org.junit.Assert.assertEquals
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
    }

    @Test
    fun exportsEscapedJsonLines() {
        val journal = VoiceDiagnosticJournal(sessionId = "s")
        journal.record(
            VoiceDiagnosticLevel.ERROR,
            "QWEN",
            "FAIL",
            "line 1\n\"line 2\"",
            mapOf("path" to "a\\b")
        )

        val json = journal.toJsonLines()
        assertTrue(json.contains("\\n"))
        assertTrue(json.contains("\\\"line 2\\\""))
        assertTrue(json.contains("a\\\\b"))
        assertEquals(1, json.lines().size)
    }
}
