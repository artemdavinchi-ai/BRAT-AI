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
        assertEquals(2L, events[0].sequence)
        assertEquals(3L, events[1].sequence)
        assertTrue(events.last().elapsedNanos >= events.first().elapsedNanos)
        assertTrue(events.all { it.threadName.isNotBlank() })
        assertEquals(2, events.last().schemaVersion)
        assertEquals(1L, events.last().droppedEventsTotal)
    }


    @Test
    fun summarySuppressesDebugButRetainsSummaryEvents() {
        val journal = VoiceDiagnosticJournal(sessionId = "summary-session")
        journal.setFullDetailEnabled(false)

        val suppressed = journal.record(
            VoiceDiagnosticLevel.DEBUG, "PCM", "CHUNK_DETAIL", "Detailed chunk",
            mapOf("samples" to "1024")
        )
        journal.record(VoiceDiagnosticLevel.INFO, "QWEN", "SYNTHESIS_COMPLETED", "Done")

        assertEquals(null, suppressed)
        assertEquals(listOf("SYNTHESIS_COMPLETED"), journal.snapshot().map { it.event })
        val metrics = journal.diagnosticMetrics()
        assertEquals(2L, metrics["recordCalls"])
        assertEquals(1L, metrics["suppressedDebugEvents"])
        assertEquals(1L, metrics["retainedEvents"])
        assertEquals(0L, metrics["droppedEvents"])
    }

    @Test
    fun journalModeCanSwitchBetweenFullAndSummaryWithinOneSession() {
        val journal = VoiceDiagnosticJournal(sessionId = "mode-switch-session")

        journal.record(VoiceDiagnosticLevel.DEBUG, "PCM", "FULL_BEFORE", "Full detail")
        journal.setFullDetailEnabled(false)
        journal.record(VoiceDiagnosticLevel.DEBUG, "PCM", "SUMMARY_SUPPRESSED", "Hidden detail")
        journal.record(VoiceDiagnosticLevel.INFO, "QWEN", "SUMMARY_EVENT", "Retained summary")
        journal.setFullDetailEnabled(true)
        journal.record(VoiceDiagnosticLevel.DEBUG, "PCM", "FULL_AFTER", "Full detail restored")

        assertEquals(
            listOf("FULL_BEFORE", "SUMMARY_EVENT", "FULL_AFTER"),
            journal.snapshot().map { it.event }
        )
        assertEquals(1L, journal.diagnosticMetrics()["suppressedDebugEvents"])
    }

    @Test
    fun fullModeRetainsDebugEvents() {
        val journal = VoiceDiagnosticJournal(sessionId = "full-session")
        journal.setFullDetailEnabled(true)

        journal.record(VoiceDiagnosticLevel.DEBUG, "PCM", "CHUNK_DETAIL", "Detailed chunk")

        assertEquals(listOf("CHUNK_DETAIL"), journal.snapshot().map { it.event })
        assertEquals(0L, journal.diagnosticMetrics()["suppressedDebugEvents"])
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
        assertTrue(json.contains("\"schemaVersion\":2"))
        assertTrue(json.contains("\"elapsedNanos\":"))
        assertTrue(json.contains("\"threadName\":"))
        assertEquals(1, json.lines().size)
    }
}
