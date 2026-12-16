package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Логика экрана памяти на фейковом хранилище: правка, удаление, история.
// Сам экран (виджеты) тестируется руками на устройстве.
class MemoryScreenLogicTest {

    private fun memoryWithVehicle(): Pair<FakeFactStorageHolder, LongTermMemory> {
        val storage = FakeFactStorageHolder()
        val memory = LongTermMemory(storage)
        memory.remember("vehicle", "Автомобиль", "Audi A4 B5", "запомни, что мой автомобиль Audi A4 B5")
        return storage to memory
    }

    @Test
    fun editChangesValueAndWritesHistory() {

        val (_, memory) = memoryWithVehicle()

        // Тап «✏» → сохранение через remember с источником «правка пользователем».
        memory.remember(
            key = "vehicle",
            label = "Автомобиль",
            value = "Volvo 240",
            source = "правка пользователем",
            confidence = 1f
        )

        assertEquals("Volvo 240", memory.get("vehicle")?.value)

        val history = memory.factHistory("vehicle")

        assertEquals(1, history.size)
        assertEquals("Audi A4 B5", history[0].oldValue)
        assertEquals("Volvo 240", history[0].newValue)
        assertEquals("правка пользователем", history[0].source)
    }

    @Test
    fun deletedFactDisappearsFromList() {

        val (_, memory) = memoryWithVehicle()

        memory.forget("vehicle")

        assertNull(memory.get("vehicle"))
        assertTrue(memory.getAll().none { it.key == "vehicle" })
        assertEquals(0, memory.getAll().size)
    }

    @Test
    fun deletingLastFactLeavesEmptyList() {

        val (_, memory) = memoryWithVehicle()

        memory.forget("vehicle")

        assertTrue(memory.getAll().isEmpty())
    }
}

// Отдельный фейк для этого файла: держит обе строки JSON.
class FakeFactStorageHolder : FactStorage {
    var factsJson: String? = null
    var historyJson: String? = null
    override fun read(): String? = factsJson
    override fun write(json: String) { factsJson = json }
    override fun readHistory(): String? = historyJson
    override fun writeHistory(json: String) { historyJson = json }
}
