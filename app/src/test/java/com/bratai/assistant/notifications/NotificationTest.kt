package com.bratai.assistant.notifications

import com.bratai.assistant.LogStorage
import com.bratai.assistant.action.Action
import com.bratai.assistant.action.ReadNotificationsExecutor
import com.bratai.assistant.action.SummarizeUnreadExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Тесты хранилища уведомлений, фильтров, важности и исполнителей.
class NotificationTest {

    private class FakeLogStorage : LogStorage {
        var json: String? = null
        override fun read(): String? = json
        override fun write(json: String) { this.json = json }
    }

    private fun notification(
        packageName: String = "org.telegram.messenger",
        appName: String = "Telegram",
        title: String = "Олег",
        text: String = "привет",
        timestamp: Long = 1000L,
        key: String = "key-1"
    ): PhoneNotification {
        return PhoneNotification(packageName, appName, title, text, timestamp, key)
    }

    // --- Фильтр мусора ---

    @Test
    fun ownNotificationsAreFiltered() {

        val store = NotificationStore(FakeLogStorage())

        assertFalse(
            store.passesFilter(notification(packageName = "com.bratai.assistant"))
        )
    }

    @Test
    fun systemServiceNotificationsAreFiltered() {

        val store = NotificationStore(FakeLogStorage())

        assertFalse(store.passesFilter(notification(packageName = "android")))
        assertFalse(
            store.passesFilter(
                notification(packageName = "com.android.providers.downloads")
            )
        )
    }

    @Test
    fun emptyTextNotificationsAreFiltered() {

        val store = NotificationStore(FakeLogStorage())

        assertFalse(
            store.passesFilter(notification(title = "", text = ""))
        )
    }

    @Test
    fun normalNotificationIsStored() {

        val store = NotificationStore(FakeLogStorage())

        assertTrue(store.add(notification()))
        assertEquals(1, store.size())
    }

    // --- Лимит 200 ---

    @Test
    fun limitEvictsOldestNotifications() {

        val store = NotificationStore(FakeLogStorage())

        for (i in 1..210) {
            store.add(
                notification(
                    title = "Уведомление $i",
                    timestamp = i.toLong(),
                    key = "key-$i"
                )
            )
        }

        assertEquals(200, store.size())
        assertEquals("Уведомление 210", store.recent(1).first().title)
        assertEquals("Уведомление 11", store.recent(200).last().title)
    }

    // --- Важность: шесть примеров ---

    @Test
    fun importanceRules() {

        val noFavorites = emptyList<String>()

        // 1. Звонок — важно.
        assertTrue(
            NotificationParser.isImportant(
                notification(
                    packageName = "com.android.dialer",
                    appName = "Телефон",
                    title = "Пропущенный вызов",
                    text = "Мама"
                ),
                noFavorites
            )
        )

        // 2. Будильник — важно.
        assertTrue(
            NotificationParser.isImportant(
                notification(
                    packageName = "com.google.android.deskclock",
                    appName = "Часы",
                    title = "Будильник",
                    text = "7:00"
                ),
                noFavorites
            )
        )

        // 3. Банк — важно.
        assertTrue(
            NotificationParser.isImportant(
                notification(
                    packageName = "ru.sberbankmobile",
                    appName = "СберБанк",
                    title = "СберБанк",
                    text = "Списание 500 ₽"
                ),
                noFavorites
            )
        )

        // 4. Сообщение от контакта из избранного — важно.
        assertTrue(
            NotificationParser.isImportant(
                notification(title = "Ольга", text = "ты где?"),
                listOf("Ольга", "Дима")
            )
        )

        // 5. Напоминание — важно.
        assertTrue(
            NotificationParser.isImportant(
                notification(
                    packageName = "com.example.notes",
                    appName = "Заметки",
                    title = "Напоминание",
                    text = "позвонить в сервис"
                ),
                noFavorites
            )
        )

        // 6. YouTube — рутинное.
        assertFalse(
            NotificationParser.isImportant(
                notification(
                    packageName = "com.google.android.youtube",
                    appName = "YouTube",
                    title = "Новые видео",
                    text = "10 подписчиков"
                ),
                noFavorites
            )
        )
    }

    // --- Исполнители ---

    @Test
    fun readNotificationsExecutorListsRecent() {

        val storage = FakeLogStorage()
        val store = NotificationStore(storage)
        store.add(notification(appName = "Telegram", title = "Олег", text = "привет", timestamp = 1000L))
        store.add(notification(appName = "YouTube", title = "Канал", text = "новое видео", timestamp = 2000L))

        val executor = ReadNotificationsExecutor(store) { true }

        val result = executor.execute(Action.ReadNotifications())

        assertTrue(result.handled)
        assertTrue(result.spoken.contains("Telegram"))
        assertTrue(result.spoken.contains("Олег"))
        assertTrue(result.spoken.contains("YouTube"))
    }

    @Test
    fun readNotificationsFiltersByApp() {

        val storage = FakeLogStorage()
        val store = NotificationStore(storage)
        store.add(notification(appName = "Telegram", title = "Олег", text = "привет"))
        store.add(
            notification(
                packageName = "com.google.android.youtube",
                appName = "YouTube",
                title = "Канал",
                text = "новое видео"
            )
        )

        val executor = ReadNotificationsExecutor(store) { true }

        val result = executor.execute(
            Action.ReadNotifications(appFilter = "telegram")
        )

        assertTrue(result.spoken.contains("Олег"))
        assertFalse(result.spoken.contains("YouTube"))
    }

    @Test
    fun noAccessReturnsHonestMessage() {

        val executor = ReadNotificationsExecutor(NotificationStore(FakeLogStorage())) { false }

        val result = executor.execute(Action.ReadNotifications())

        assertTrue(result.handled)
        assertTrue(result.spoken.contains("дай доступ"))
    }

    @Test
    fun summarizeShowsImportantOnly() {

        val storage = FakeLogStorage()
        val store = NotificationStore(storage)

        store.add(
            notification(
                packageName = "ru.sberbankmobile",
                appName = "СберБанк",
                title = "СберБанк",
                text = "Списание",
                timestamp = 1000L
            )
        )
        store.add(
            notification(
                packageName = "com.google.android.youtube",
                appName = "YouTube",
                title = "Канал",
                text = "видео",
                timestamp = 2000L
            )
        )

        val executor = SummarizeUnreadExecutor(
            store,
            { true },
            { emptyList() },
            { 1000L + 3600_000L }
        )

        val result = executor.execute(Action.SummarizeUnread)

        assertTrue(result.spoken.contains("СберБанк"))
        assertFalse(result.spoken.contains("YouTube"))
    }

    @Test
    fun summarizeLimitsToMany() {

        val storage = FakeLogStorage()
        val store = NotificationStore(storage)

        for (i in 1..7) {
            store.add(
                notification(
                    packageName = "com.google.android.deskclock",
                    appName = "Часы",
                    title = "Будильник $i",
                    timestamp = i.toLong(),
                    key = "k$i"
                )
            )
        }

        val executor = SummarizeUnreadExecutor(
            store,
            { true },
            { emptyList() },
            { 1000L }
        )

        val result = executor.execute(Action.SummarizeUnread)

        assertTrue(result.spoken.startsWith("Слишком много, покажу три"))
    }

    @Test
    fun entriesSurviveReload() {

        val storage = FakeLogStorage()

        val first = NotificationStore(storage)
        first.add(notification())

        val second = NotificationStore(storage)

        assertEquals(1, second.size())
        assertEquals("привет", second.recent(1).first().text)
    }
}
