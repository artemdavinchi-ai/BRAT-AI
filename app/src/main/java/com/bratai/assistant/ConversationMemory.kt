
package com.bratai.assistant

enum class ConversationRole {
    USER,
    ASSISTANT
}

data class ConversationEntry(
    val role: ConversationRole,
    val text: String
)

class ConversationMemory(
    private val maxEntries: Int = 10
) {

    private val history = mutableListOf<ConversationEntry>()

    // Сохраняем реплику пользователя
    fun addUserMessage(text: String) {
        addEntry(
            ConversationEntry(
                ConversationRole.USER,
                text
            )
        )
    }

    // Сохраняем ответ БРАТ AI
    fun addAssistantMessage(text: String) {
        addEntry(
            ConversationEntry(
                ConversationRole.ASSISTANT,
                text
            )
        )
    }

    // Добавляем запись и ограничиваем размер истории
    private fun addEntry(entry: ConversationEntry) {

        if (entry.text.isBlank()) return

        history.add(entry)

        while (history.size > maxEntries) {
            history.removeAt(0)
        }
    }

    // Получаем последние реплики
    fun getRecentHistory(): List<ConversationEntry> {
        return history.toList()
    }

    // Получаем последнюю фразу пользователя
    fun getLastUserMessage(): String? {
        return history.lastOrNull {
            it.role == ConversationRole.USER
        }?.text
    }

    // Получаем последний ответ помощника
    fun getLastAssistantMessage(): String? {
        return history.lastOrNull {
            it.role == ConversationRole.ASSISTANT
        }?.text
    }

    // Очищаем историю
    fun clear() {
        history.clear()
    }

    // Количество сохранённых реплик
    fun size(): Int {
        return history.size
    }
}
