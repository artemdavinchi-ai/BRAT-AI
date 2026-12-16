package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Фейковое хранилище: те же строки JSON, что и SharedPreferences,
// только в памяти процесса. Позволяет тестировать LongTermMemory на JVM.
private class FakeFactStorage : FactStorage {

    var factsJson: String? = null
    var historyJson: String? = null

    override fun read(): String? = factsJson

    override fun write(json: String) {
        factsJson = json
    }

    override fun readHistory(): String? = historyJson

    override fun writeHistory(json: String) {
        historyJson = json
    }
}

class LongTermMemoryTest {

    private fun newMemory(storage: FakeFactStorage = FakeFactStorage()): Pair<FakeFactStorage, LongTermMemory> {
        return storage to LongTermMemory(storage)
    }

    @Test
    fun remembersFactWithSourceAndConfidence() {

        val (_, memory) = newMemory()

        memory.remember(
            key = "vehicle",
            label = "Автомобиль",
            value = "Volvo 240",
            source = "запомни, что мой автомобиль Volvo 240",
            confidence = 0.9f
        )

        val fact = memory.get("vehicle")

        assertEquals("Volvo 240", fact?.value)
        assertEquals("Автомобиль", fact?.label)
        assertEquals("запомни, что мой автомобиль Volvo 240", fact?.source)
        assertEquals(0.9f, fact?.confidence)
    }

    @Test
    fun defaultsAreEmptySourceAndFullConfidence() {

        val (_, memory) = newMemory()

        memory.remember(key = "name", label = "Имя", value = "Артём")

        val fact = memory.get("name")

        assertEquals("", fact?.source)
        assertEquals(1f, fact?.confidence)
    }

    @Test
    fun rewritingValueAppendsHistoryEntry() {

        val (storage, memory) = newMemory()

        memory.remember("vehicle", "Автомобиль", "Audi A4 B5", "фраза про Audi")
        memory.remember("vehicle", "Автомобиль", "Volvo 240", "фраза про Volvo")

        assertEquals("Volvo 240", memory.get("vehicle")?.value)

        val history = memory.factHistory("vehicle")

        assertEquals(1, history.size)
        assertEquals("Audi A4 B5", history[0].oldValue)
        assertEquals("Volvo 240", history[0].newValue)
        assertEquals("фраза про Volvo", history[0].source)
        assertTrue(storage.historyJson!!.contains("\"oldValue\":\"Audi A4 B5\""))
    }

    @Test
    fun unchangedValueDoesNotAppendHistory() {

        val (_, memory) = newMemory()

        memory.remember("name", "Имя", "Артём", "раз")
        memory.remember("name", "Имя", "Артём", "два")

        assertEquals(0, memory.factHistory("name").size)
    }

    @Test
    fun factHistoryReturnsOnlyRequestedKeyNewestFirst() {

        val (_, memory) = newMemory()

        memory.remember("name", "Имя", "Артём", "первая фраза")
        memory.remember("vehicle", "Автомобиль", "Audi", "вторая фраза")
        memory.remember("vehicle", "Автомобиль", "Volvo", "третья фраза")

        val history = memory.factHistory("vehicle")

        assertEquals(1, history.size)
        assertEquals("третья фраза", history[0].source)
        assertNull(memory.factHistory("name").firstOrNull { it.key == "vehicle" })
    }

    @Test
    fun factsSurviveReloadThroughStorage() {

        val (storage, first) = newMemory()

        first.remember("vehicle", "Автомобиль", "Audi A4 B5", "старая фраза")
        first.remember("vehicle", "Автомобиль", "Volvo 240", "фраза", 0.8f)

        val second = LongTermMemory(storage)
        val fact = second.get("vehicle")

        assertEquals("Volvo 240", fact?.value)
        assertEquals("фраза", fact?.source)
        assertEquals(0.8f, fact?.confidence)

        val history = second.factHistory("vehicle")

        assertEquals(1, history.size)
        assertEquals("Audi A4 B5", history[0].oldValue)
    }

    @Test
    fun migratesOldJsonWithoutNewFields() {

        val storage = FakeFactStorage()
        // Старый формат из org.json: только key/label/value/updatedAt.
        storage.factsJson =
            "[{\"key\":\"user_name\",\"label\":\"Имя\",\"value\":\"Артём\",\"updatedAt\":1700000000000}]"

        val memory = LongTermMemory(storage)
        val fact = memory.get("user_name")

        assertEquals("Артём", fact?.value)
        assertEquals("Имя", fact?.label)
        assertEquals("", fact?.source)
        assertEquals(1f, fact?.confidence)
    }

    @Test
    fun brokenJsonDoesNotCrashAndMemoryStaysUsable() {

        val storage = FakeFactStorage()
        storage.factsJson = "{\"facts\": [ сломано"

        val memory = LongTermMemory(storage)

        assertNull(memory.get("anything"))

        memory.remember("name", "Имя", "Артём", "фраза после сбоя")

        assertEquals("Артём", memory.get("name")?.value)
    }

    @Test
    fun specialCharactersSurviveRoundTrip() {

        val (storage, first) = newMemory()

        val tricky = "сказал: \"привет\" и \\ всё\nвторая строка\tтаб"

        first.remember("quote", "Цитата", tricky, "источник \"с кавычками\"\\и слэш")

        val second = LongTermMemory(storage)

        assertEquals(tricky, second.get("quote")?.value)
        assertEquals("источник \"с кавычками\"\\и слэш", second.get("quote")?.source)
    }

    @Test
    fun historyLimitKeepsNewestTwoHundred() {

        val (_, memory) = newMemory()

        memory.remember("counter", "Счётчик", "v0")

        for (i in 1..210) {
            memory.remember("counter", "Счётчик", "v$i")
        }

        val history = memory.factHistory("counter")

        assertEquals(200, history.size)
        assertEquals("v210", history.first().newValue)
        assertEquals("v10", history.last().oldValue)
    }

    @Test
    fun blankInputIsIgnored() {

        val (storage, memory) = newMemory()

        memory.remember("", "Имя", "Артём")
        memory.remember("name", "", "Артём")
        memory.remember("name", "Имя", "   ")

        assertNull(memory.get(""))
        assertNull(memory.get("name"))
        assertTrue(storage.factsJson == null || storage.factsJson == "[]")
    }

    @Test
    fun forgetKeepsHistoryButClearWipesEverything() {

        val storage = FakeFactStorage()
        val first = LongTermMemory(storage)

        first.remember("vehicle", "Автомобиль", "Audi", "фраза")
        first.remember("vehicle", "Автомобиль", "Volvo", "вторая фраза")
        first.forget("vehicle")

        assertNull(first.get("vehicle"))
        assertEquals(1, LongTermMemory(storage).factHistory("vehicle").size)

        first.clear()

        val third = LongTermMemory(storage)

        assertNull(third.get("vehicle"))
        assertTrue(third.factHistory("vehicle").isEmpty())
    }
}
