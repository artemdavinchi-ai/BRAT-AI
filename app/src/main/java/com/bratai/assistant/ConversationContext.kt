
package com.bratai.assistant

class ConversationContext {

    // Тема, о которой сейчас идёт разговор
    private var currentTopic: String? = null

    // Какой дополнительный факт ожидаем от пользователя
    private var pendingFactKey: String? = null

    fun setTopic(topic: String) {
        currentTopic = topic
    }

    fun getTopic(): String? {
        return currentTopic
    }

    fun setPendingFact(key: String) {
        pendingFactKey = key
    }

    fun getPendingFact(): String? {
        return pendingFactKey
    }

    fun consumePendingFact(): String? {
        val key = pendingFactKey
        pendingFactKey = null
        return key
    }

    fun clearPendingFact() {
        pendingFactKey = null
    }

    fun clear() {
        currentTopic = null
        pendingFactKey = null
    }
}
