package com.bratai.assistant

import android.content.Context
import android.content.SharedPreferences

class ConversationContext {

    // Тема, о которой сейчас идёт разговор
    private var currentTopic: String? = null

    // Какой дополнительный факт ожидаем от пользователя
    private var pendingFactKey: String? = null

    private var preferences: SharedPreferences? = null

    // Подключаем постоянное хранилище и восстанавливаем контекст.
    // Вызывается из MainActivity после создания приложения.
    fun initialize(context: Context) {
        preferences = context.applicationContext.getSharedPreferences(
            PREFERENCES_NAME,
            Context.MODE_PRIVATE
        )

        currentTopic = preferences?.getString(KEY_CURRENT_TOPIC, null)
        pendingFactKey = preferences?.getString(KEY_PENDING_FACT, null)
    }

    fun setTopic(topic: String) {
        currentTopic = topic
        save()
    }

    fun getTopic(): String? {
        return currentTopic
    }

    fun setPendingFact(key: String) {
        pendingFactKey = key
        save()
    }

    fun getPendingFact(): String? {
        return pendingFactKey
    }

    fun consumePendingFact(): String? {
        val key = pendingFactKey
        pendingFactKey = null
        save()
        return key
    }

    fun clearPendingFact() {
        pendingFactKey = null
        save()
    }

    fun clear() {
        currentTopic = null
        pendingFactKey = null
        save()
    }

    private fun save() {
        val editor = preferences?.edit() ?: return

        if (currentTopic == null) {
            editor.remove(KEY_CURRENT_TOPIC)
        } else {
            editor.putString(KEY_CURRENT_TOPIC, currentTopic)
        }

        if (pendingFactKey == null) {
            editor.remove(KEY_PENDING_FACT)
        } else {
            editor.putString(KEY_PENDING_FACT, pendingFactKey)
        }

        editor.apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "brat_conversation_context"
        const val KEY_CURRENT_TOPIC = "current_topic"
        const val KEY_PENDING_FACT = "pending_fact"
    }
}
