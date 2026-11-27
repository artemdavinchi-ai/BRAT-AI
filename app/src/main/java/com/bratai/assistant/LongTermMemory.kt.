
package com.bratai.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class MemoryFact(
    val key: String,
    val label: String,
    val value: String,
    val updatedAt: Long
)

class LongTermMemory(context: Context) {

    private val preferences =
        context.getSharedPreferences(
            "brat_long_term_memory",
            Context.MODE_PRIVATE
        )

    private val facts = mutableMapOf<String, MemoryFact>()

    init {
        loadFacts()
    }

    // Сохраняем новый факт или обновляем существующий
    fun remember(
        key: String,
        label: String,
        value: String
    ) {

        if (
            key.isBlank() ||
            label.isBlank() ||
            value.isBlank()
        ) return

        val fact = MemoryFact(
            key = key,
            label = label,
            value = value.trim(),
            updatedAt = System.currentTimeMillis()
        )

        facts[key] = fact

        saveFacts()
    }

    // Получаем факт по ключу
    fun get(key: String): MemoryFact? {
        return facts[key]
    }

    // Получаем все сохранённые факты
    fun getAll(): List<MemoryFact> {
        return facts.values.sortedByDescending {
            it.updatedAt
        }
    }

    // Удаляем конкретный факт
    fun forget(key: String) {
        facts.remove(key)
        saveFacts()
    }

    // Полностью очищаем долгосрочную память
    fun clear() {
        facts.clear()
        saveFacts()
    }

    // Сохраняем факты на телефоне
    private fun saveFacts() {

        val array = JSONArray()

        facts.values.forEach { fact ->

            val item = JSONObject().apply {
                put("key", fact.key)
                put("label", fact.label)
                put("value", fact.value)
                put("updatedAt", fact.updatedAt)
            }

            array.put(item)
        }

        preferences.edit()
            .putString("facts", array.toString())
            .apply()
    }

    // Восстанавливаем факты после запуска приложения
    private fun loadFacts() {

        val saved =
            preferences.getString("facts", null) ?: return

        try {

            val array = JSONArray(saved)

            for (i in 0 until array.length()) {

                val item = array.getJSONObject(i)

                val fact = MemoryFact(
                    key = item.getString("key"),
                    label = item.getString("label"),
                    value = item.getString("value"),
                    updatedAt = item.getLong("updatedAt")
                )

                facts[fact.key] = fact
            }

        } catch (e: Exception) {

            facts.clear()
            saveFacts()
        }
    }
}
