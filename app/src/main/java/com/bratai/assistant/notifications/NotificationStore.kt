package com.bratai.assistant.notifications

import com.bratai.assistant.LogStorage
import com.bratai.assistant.JsonCodec

// Уведомление телефона: минимум, который нужен BRAT для ответа.
data class PhoneNotification(
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val timestamp: Long,
    val key: String
)

// Хранилище уведомлений: последние 200, фильтр мусора на входе.
// Хранилище через LogStorage — тот же контракт, что у журнала понимания.
class NotificationStore(
    private val storage: LogStorage
) {

    companion object {
        const val LIMIT = 200

        // Свои и служебные системные пакеты не сохраняем.
        val EXCLUDED_PACKAGES = setOf(
            "com.bratai.assistant",
            "android",
            "com.android.providers.downloads"
        )
    }

    private val notifications = ArrayList<PhoneNotification>()

    init {
        storage.read()?.let { saved ->
            notifications.addAll(fromJson(saved))
        }
    }

    // Добавляем уведомление, если оно проходит фильтр.
    fun add(notification: PhoneNotification): Boolean {

        if (!passesFilter(notification)) {
            return false
        }

        notifications.add(notification)
        trim()
        save()

        return true
    }

    fun passesFilter(notification: PhoneNotification): Boolean {

        if (notification.packageName in EXCLUDED_PACKAGES) {
            return false
        }

        if (notification.title.isBlank() && notification.text.isBlank()) {
            return false
        }

        return true
    }

    // Последние N, свежие сверху.
    fun recent(count: Int): List<PhoneNotification> {
        return notifications.reversed().take(count)
    }

    // Фильтр по приложению: по имени пакета или названию приложения.
    fun byPackage(keyword: String, count: Int): List<PhoneNotification> {

        return notifications
            .filter {
                it.packageName.contains(keyword, ignoreCase = true) ||
                    it.appName.contains(keyword, ignoreCase = true)
            }
            .reversed()
            .take(count)
    }

    fun size(): Int {
        return notifications.size
    }

    private fun trim() {
        while (notifications.size > LIMIT) {
            notifications.removeAt(0)
        }
    }

    private fun save() {
        storage.write(toJson(notifications))
    }
}

// Важность уведомлений — правила в одном месте: звонки, будильники,
// банк, контакты из избранного, напоминания. Всё прочее — рутинное.
object NotificationParser {

    // Банковские приложения — по куску имени пакета.
    private val bankPackages = listOf(
        "sberbank",
        "tinkoff",
        "tbank",
        "vtb",
        "alfabank",
        "alfa-bank",
        "gazprombank",
        "raiffeisen",
        "psbank",
        "skbbank",
        "mtsbank",
        "bank"
    )

    // Звонки и будильники — по куску имени пакета.
    private val callPackages = listOf(
        "dialer",
        "telecom",
        "incallui",
        "phone"
    )

    private val clockPackages = listOf(
        "deskclock",
        "alarmclock",
        ".clock"
    )

    private val reminderWords = listOf(
        "напоминание",
        "reminder"
    )

    fun isImportant(
        notification: PhoneNotification,
        favoriteContacts: List<String>
    ): Boolean {

        val pkg = notification.packageName.lowercase()

        if (callPackages.any { pkg.contains(it) }) return true
        if (clockPackages.any { pkg.contains(it) }) return true
        if (bankPackages.any { pkg.contains(it) }) return true

        val text = (notification.title + " " + notification.text).lowercase()

        if (reminderWords.any { text.contains(it) }) return true

        // Сообщение от контакта из избранного: имя в заголовке уведомления.
        val title = notification.title.lowercase()
        if (favoriteContacts.any { contact ->
                contact.isNotBlank() && title.contains(contact.lowercase())
            }
        ) {
            return true
        }

        return false
    }
}

internal fun notificationsFromJson(json: String): List<PhoneNotification> {
    return try {
        JsonCodec.parseArray(json).map { item ->
            PhoneNotification(
                packageName = JsonCodec.string(item, "packageName"),
                appName = JsonCodec.stringOr(item, "appName", ""),
                title = JsonCodec.stringOr(item, "title", ""),
                text = JsonCodec.stringOr(item, "text", ""),
                timestamp = JsonCodec.long(item, "timestamp"),
                key = JsonCodec.stringOr(item, "key", "")
            )
        }
    } catch (e: Exception) {
        emptyList()
    }
}

internal fun notificationsToJson(items: List<PhoneNotification>): String {
    return JsonCodec.writeArray(items.map { item ->
        linkedMapOf(
            "packageName" to JsonCodec.Field.Text(item.packageName),
            "appName" to JsonCodec.Field.Text(item.appName),
            "title" to JsonCodec.Field.Text(item.title),
            "text" to JsonCodec.Field.Text(item.text),
            "timestamp" to JsonCodec.Field.Whole(item.timestamp),
            "key" to JsonCodec.Field.Text(item.key)
        )
    })
}

private fun NotificationStore.fromJson(json: String): List<PhoneNotification> =
    notificationsFromJson(json)

private fun NotificationStore.toJson(items: List<PhoneNotification>): String =
    notificationsToJson(items)
