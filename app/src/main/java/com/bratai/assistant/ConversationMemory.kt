
package com.bratai.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class ConversationRole {
    USER,
    ASSISTANT
}

data class ConversationEntry(
    val role: ConversationRole,
    val text: String
)

class ConversationMemory(
    context: Context,
    private val maxEntries: Int = 10
) {

    private val preferences =
        context.getSharedPreferences(
            "brat_conversation_memory",
            Context.MODE_PRIVATE
        )

    private val history = mutableListOf<ConversationEntry>()

    init {
        loadHistory()
    }

    fun addUserMessage(text: String) {
        addEntry(
            ConversationEntry(
                ConversationRole.USER,
                text
            )
        )
    }

    fun addAssistantMessage(text: String) {
        addEntry(
            ConversationEntry(
                ConversationRole.ASSISTANT,
                text
            )
        )
    }

    private fun addEntry(entry: ConversationEntry) {

        if (entry.text.isBlank()) return

        history.add(entry)

        while (history.size > maxEntries) {
            history.removeAt(0)
        }

        saveHistory()
    }

    private fun saveHistory() {

        val jsonArray = JSONArray()

        history.forEach { entry ->

            val jsonObject = JSONObject().apply {
                put("role", entry.role.name)
                put("text", entry.text)
            }

            jsonArray.put(jsonObject)
        }

        preferences.edit()
            .putString("history", jsonArray.toString())
            .apply()
    }

    private fun loadHistory() {

        val savedHistory =
            preferences.getString("history", null) ?: return

        try {

            val jsonArray = JSONArray(savedHistory)

            for (i in 0 until jsonArray.length()) {

                val item = jsonArray.getJSONObject(i)

                val role = ConversationRole.valueOf(
                    item.getString("role")
                )

                val text = item.getString("text")

                history.add(
                    ConversationEntry(role, text)
                )
            }

            while (history.size > maxEntries) {
                history.removeAt(0)
            }

        } catch (e: Exception) {

            history.clear()
            saveHistory()
        }
    }

    fun getRecentHistory(): List<ConversationEntry> {
        return history.toList()
    }

    fun getLastUserMessage(): String? {
        return history.lastOrNull {
            it.role == ConversationRole.USER
        }?.text
    }

    fun getLastAssistantMessage(): String? {
        return history.lastOrNull {
            it.role == ConversationRole.ASSISTANT
        }?.text
    }

    fun clear() {
        history.clear()
        saveHistory()
    }

    fun size(): Int {
        return history.size
    }
}
