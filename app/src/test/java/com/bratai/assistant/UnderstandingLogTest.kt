package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Тесты журнала понимания на фейковом хранилище.
class UnderstandingLogTest {

    private class FakeLogStorage : LogStorage {
        var json: String? = null
        override fun read(): String? = json
        override fun write(json: String) { this.json = json }
    }

    @Test
    fun entryIsAddedWithIdAndTimestamp() {

        val log = UnderstandingLog(FakeLogStorage())

        val id = log.add("открой телеграм", "OpenApp", "HIGH")

        assertEquals(1L, id)

        val entry = log.all().single()

        assertEquals("открой телеграм", entry.phrase)
        assertEquals("OpenApp", entry.resolved)
        assertEquals("HIGH", entry.confidence)
        assertNull(entry.executed)
        assertNull(entry.correction)
    }

    @Test
    fun updateSetsExecutedExecutorId() {

        val log = UnderstandingLog(FakeLogStorage())

        val id = log.add("который час", "TellTime", "HIGH")

        log.update(id, "time")

        assertEquals("time", log.all().single().executed)
    }

    @Test
    fun correctionIsSavedOnSameEntry() {

        val log = UnderstandingLog(FakeLogStorage())

        val id = log.add("поставь что-нибудь спокойное", "Unknown", "LOW")

        log.setCorrection(id, "включи спокойную музыку")

        val entry = log.all().single()

        assertEquals("включи спокойную музыку", entry.correction)
        assertEquals("поставь что-нибудь спокойное", entry.phrase)
    }

    @Test
    fun newestEntriesComeFirst() {

        val log = UnderstandingLog(FakeLogStorage())

        log.add("первая", "Unknown", "LOW")
        log.add("вторая", "Unknown", "LOW")
        log.add("третья", "Unknown", "LOW")

        assertEquals("третья", log.all()[0].phrase)
        assertEquals("первая", log.all().last().phrase)
    }

    @Test
    fun limitEvictsOldestEntries() {

        val log = UnderstandingLog(FakeLogStorage())

        for (i in 1..510) {
            log.add("фраза $i", "Unknown", "LOW")
        }

        assertEquals(500, log.size())
        assertEquals("фраза 510", log.all().first().phrase)
        assertEquals("фраза 11", log.all().last().phrase)
    }

    @Test
    fun correctionsFilterReturnsOnlyCorrected() {

        val log = UnderstandingLog(FakeLogStorage())

        val firstId = log.add("непонятная фраза", "Unknown", "LOW")
        log.add("открой телеграм", "OpenApp", "HIGH")
        val thirdId = log.add("ещё одна фраза", "Unknown", "LOW")

        log.setCorrection(firstId, "вот что я имел в виду")
        log.setCorrection(thirdId, "поправка третья")

        val corrected = log.withCorrections()

        assertEquals(2, corrected.size)
        assertTrue(corrected.none { it.phrase == "открой телеграм" })
    }

    @Test
    fun entriesSurviveReload() {

        val storage = FakeLogStorage()

        val first = UnderstandingLog(storage)
        val id = first.add("запомни машину", "Запоминание факта", "HIGH")
        first.update(id, "memory")
        first.setCorrection(id, "запомни мой автомобиль")

        val second = UnderstandingLog(storage)
        val entry = second.all().single()

        assertEquals("запомни машину", entry.phrase)
        assertEquals("memory", entry.executed)
        assertEquals("запомни мой автомобиль", entry.correction)
    }

    @Test
    fun brokenJsonDoesNotCrash() {

        val storage = FakeLogStorage()
        storage.json = "[{сломано"

        val log = UnderstandingLog(storage)

        assertEquals(0, log.size())

        log.add("после сбоя", "Unknown", "LOW")

        assertEquals(1, log.size())
    }
}
