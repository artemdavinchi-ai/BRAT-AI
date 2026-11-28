package com.bratai.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MemoryFactExtractorTest {

    @Test
    fun extractsUserName() {
        val fact = MemoryFactExtractor.extract("Меня зовут Артём")

        assertNotNull(fact)
        assertEquals("name", fact?.key)
        assertEquals("Артём", fact?.value)
    }

    @Test
    fun extractsVehicleAndSetsVehicleContext() {
        val context = ConversationContext()

        val fact = MemoryFactExtractor.extract("Моя машина Audi A4 B5", context)

        assertNotNull(fact)
        assertEquals("vehicle", fact?.key)
        assertEquals("Audi A4 B5", fact?.value)
        assertEquals("vehicle", context.getTopic())
    }

    @Test
    fun extractsVehicleColorFromFollowUpContext() {
        val context = ConversationContext()
        context.setTopic("vehicle")

        val fact = MemoryFactExtractor.extract("Бежевая", context)

        assertNotNull(fact)
        assertEquals("vehicle_color", fact?.key)
        assertEquals("бежевая", fact?.value)
    }

    @Test
    fun extractsRoleAndFieldFromOneSentence() {
        val context = ConversationContext()

        val fact = MemoryFactExtractor.extract(
            "Я работаю начальником охраны в сфере безопасности",
            context
        )

        assertNotNull(fact)
        assertEquals("work_role", fact?.key)
        assertEquals("начальником охраны", fact?.value)
        assertEquals(1, fact?.additionalFacts?.size)
        assertEquals("work_field", fact?.additionalFacts?.firstOrNull()?.key)
        assertEquals("безопасности", fact?.additionalFacts?.firstOrNull()?.value)
        assertEquals("work", context.getTopic())
    }

    @Test
    fun ignoresBlankInput() {
        assertNull(MemoryFactExtractor.extract("   "))
    }
}
