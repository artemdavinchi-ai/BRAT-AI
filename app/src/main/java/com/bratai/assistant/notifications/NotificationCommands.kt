package com.bratai.assistant.notifications

import com.bratai.assistant.AssistantCommand
import java.util.Locale

// Строгий разбор вопросов об уведомлениях:
// «что мне пришло», «что пишут в телеграме», «что важного».
object NotificationCommands {

    // Ключевые слова приложений — по куску имени пакета.
    private val appKeywords = mapOf(
        "телеграм" to "telegram",
        "телеграмм" to "telegram",
        "telegram" to "telegram",
        "ютуб" to "youtube",
        "youtube" to "youtube",
        "ватсап" to "whatsapp",
        "whatsapp" to "whatsapp",
        "вайбер" to "viber",
        "viber" to "viber",
        "вконтакте" to "vk",
        "почт" to "mail",
        "gmail" to "gmail"
    )

    fun parse(phrase: String): AssistantCommand? {

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        // «Что важного» — сводка важного.
        if (text.contains("что важного") ||
            text.contains("что важно") ||
            text.contains("есть что важное")
        ) {
            return AssistantCommand.SummarizeUnread
        }

        // «Что мне пришло» — последние уведомления.
        if (text.contains("что мне пришло") ||
            text.contains("что пришло") ||
            text.contains("что пришло на телефон")
        ) {
            return AssistantCommand.ReadNotifications(appFilter = null)
        }

        // «Что пишут в X» — фильтр по приложению.
        if (text.startsWith("что пишут") || text.contains("что пишут")) {

            appKeywords.forEach { (keyword, packageKeyword) ->
                if (text.contains(keyword)) {
                    return AssistantCommand.ReadNotifications(appFilter = packageKeyword)
                }
            }

            return AssistantCommand.ReadNotifications(appFilter = null)
        }

        return null
    }
}
