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
class SharedPreferencesLogStorage(context: Context) : LogStorage {

    private val preferences =
        context.getSharedPreferences(
            "brat_understanding_log",
            Context.MODE_PRIVATE
        )

    override fun read(): String? {
        return preferences.getString("entries", null)
    }

    override fun write(json: String) {
        preferences.edit()
            .putString("entries", json)
            .apply()
    }
}
