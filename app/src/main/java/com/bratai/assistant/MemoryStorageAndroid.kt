package com.bratai.assistant

import android.content.Context

// Android-реализация хранилища памяти: SharedPreferences с тем же файлом
// brat_long_term_memory, что и раньше — ранее сохранённые факты читаются.
// Содержимое — строка JSON, разбор делает MemoryJson в LongTermMemory.kt.
class SharedPreferencesFactStorage(context: Context) : FactStorage {

    private val preferences =
        context.getSharedPreferences(
            "brat_long_term_memory",
            Context.MODE_PRIVATE
        )

    override fun read(): String? {
        return preferences.getString("facts", null)
    }

    override fun write(json: String) {
        preferences.edit()
            .putString("facts", json)
            .apply()
    }

    override fun readHistory(): String? {
        return preferences.getString("history", null)
    }

    override fun writeHistory(json: String) {
        preferences.edit()
            .putString("history", json)
            .apply()
    }
}

// Хранилище журнала понимания: отдельный файл brat_understanding_log.
// Имя preferences и ключ настраиваются — тот же контракт используется
// для хранилища уведомлений (brat_notifications).
class SharedPreferencesLogStorage(
    context: Context,
    private val preferencesName: String = "brat_understanding_log",
    private val entriesKey: String = "entries"
) : LogStorage {

    private val preferences =
        context.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE
        )

    override fun read(): String? {
        return preferences.getString(entriesKey, null)
    }

    override fun write(json: String) {
        preferences.edit()
            .putString(entriesKey, json)
            .apply()
    }
}
