package com.bratai.assistant.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

// Слушатель уведомлений: сохраняет базовый минимум в
// SharedPreferences (brat_notifications) через NotificationStore.
// Фильтр мусора — внутри хранилища, свои и служебные не сохраняются.
class BratNotificationListener : NotificationListenerService() {

    private var store: NotificationStore? = null

    override fun onCreate() {
        super.onCreate()
        store = NotificationStore(
            com.bratai.assistant.SharedPreferencesLogStorage(
                this,
                PREFERENCES_NAME
            )
        )
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {

        val notification = sbn ?: return

        val extras = notification.notification?.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        store?.add(
            PhoneNotification(
                packageName = notification.packageName ?: "",
                appName = appNameFor(notification.packageName ?: ""),
                title = title,
                text = text,
                timestamp = notification.postTime,
                key = notification.key ?: ""
            )
        )
    }

    private fun appNameFor(packageName: String): String {

        return try {
            packageManager
                .getApplicationInfo(packageName, 0)
                .loadLabel(packageManager)
                .toString()
        } catch (e: Exception) {
            packageName
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "brat_notifications"
    }
}
