package com.bratai.assistant.action

import android.content.Context
import com.bratai.assistant.AppTarget
import com.bratai.assistant.MusicAction
import com.bratai.assistant.MusicController
import com.bratai.assistant.notifications.NotificationParser
import com.bratai.assistant.notifications.NotificationStore
import com.bratai.assistant.notifications.PhoneNotification
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// Исполнитель открытия приложений. Пакеты перечислены здесь —
// CommandParser остаётся без изменений.
class AppExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "app"

    override fun canExecute(action: Action): Boolean {
        return action is Action.OpenApp
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.OpenApp) return ExecutionResult.NOT_HANDLED

        val packages = packagesFor(action.target)
        val appName = displayNameFor(action.target)

        for (packageName in packages) {

            val launchIntent =
                context.packageManager.getLaunchIntentForPackage(packageName)

            if (launchIntent != null) {

                try {
                    context.startActivity(launchIntent)

                    return ExecutionResult(
                        spoken = "Открываю $appName",
                        status = "Открываю $appName",
                        handled = true
                    )

                } catch (e: Exception) {
                    // Проверяем следующий вариант.
                }
            }
        }

        return ExecutionResult(
            spoken = "$appName не установлен или недоступен",
            status = "$appName не найден",
            handled = true
        )
    }

    private fun packagesFor(target: AppTarget): List<String> {

        return when (target) {

            AppTarget.TELEGRAM -> listOf(
                "org.telegram.messenger",
                "org.thunderdog.challegram"
            )

            AppTarget.SPOTIFY -> listOf("com.spotify.music")

            AppTarget.TIKTOK -> listOf("com.zhiliaoapp.musically")
        }
    }

    private fun displayNameFor(target: AppTarget): String {

        return when (target) {

            AppTarget.TELEGRAM -> "Telegram"
            AppTarget.SPOTIFY -> "Spotify"
            AppTarget.TIKTOK -> "TikTok"
        }
    }
}

// Исполнитель управления музыкой: медиа-ключи через MusicController.
class MusicExecutor(
    private val controller: MusicController
) : ActionExecutor {

    override val id = "music"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Music || action is Action.ListenToMusic
    }

    override fun execute(action: Action): ExecutionResult {

        return when (action) {

            is Action.ListenToMusic -> {

                controller.play()

                ExecutionResult(
                    spoken = "Давай послушаем музыку",
                    status = "Запускаю воспроизведение",
                    handled = true
                )
            }

            is Action.Music -> executeMusic(action.action)

            else -> ExecutionResult.NOT_HANDLED
        }
    }

    private fun executeMusic(musicAction: MusicAction): ExecutionResult {

        return when (musicAction) {

            MusicAction.PLAY,
            MusicAction.RESUME -> {
                controller.play()
                ExecutionResult(
                    spoken = "Отправляю команду воспроизведения",
                    status = "Команда отправлена: воспроизведение",
                    handled = true
                )
            }

            MusicAction.PAUSE -> {
                controller.pause()
                ExecutionResult(
                    spoken = "Отправляю команду паузы",
                    status = "Команда отправлена: пауза",
                    handled = true
                )
            }

            MusicAction.STOP -> {
                controller.stop()
                ExecutionResult(
                    spoken = "Хорошо, выключаю музыку",
                    status = "Музыка остановлена",
                    handled = true
                )
            }

            MusicAction.NEXT -> {
                controller.next()
                ExecutionResult(
                    spoken = "Переключаю на следующий трек",
                    status = "Команда отправлена: следующий трек",
                    handled = true
                )
            }

            MusicAction.PREVIOUS -> {
                controller.previous()
                ExecutionResult(
                    spoken = "Переключаю на предыдущий трек",
                    status = "Команда отправлена: предыдущий трек",
                    handled = true
                )
            }
        }
    }
}

// Исполнитель времени. Часы передаются снаружи, поэтому класс чистый
// и покрыт unit-тестами.
class TimeExecutor(
    private val clock: () -> LocalTime = { LocalTime.now() }
) : ActionExecutor {

    override val id = "time"

    override fun canExecute(action: Action): Boolean {
        return action is Action.TellTime
    }

    override fun execute(action: Action): ExecutionResult {

        val time = clock().format(DateTimeFormatter.ofPattern("HH:mm"))

        return ExecutionResult(
            spoken = "Сейчас $time",
            status = "Время: $time",
            handled = true
        )
    }
}

// Исполнитель «повтори». Фразу берёт через колбэк — реестр не лезет в Activity.
class RepeatExecutor(
    private val lastPhrase: () -> String
) : ActionExecutor {

    override val id = "repeat"

    override fun canExecute(action: Action): Boolean {
        return action is Action.RepeatPrevious
    }

    override fun execute(action: Action): ExecutionResult {

        val phrase = lastPhrase()

        return if (phrase.isNotBlank()) {
            ExecutionResult(
                spoken = "Ты сказал: $phrase",
                status = "Повторил предыдущую фразу",
                handled = true
            )
        } else {
            ExecutionResult(
                spoken = "Пока нечего повторять",
                status = "Пока нечего повторять",
                handled = true
            )
        }
    }
}

// Исполнитель уточняющего вопроса: просто озвучивает текст вопроса.
class ClarifyExecutor : ActionExecutor {

    override val id = "clarify"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Clarify
    }

    override fun execute(action: Action): ExecutionResult {

        val question = (action as? Action.Clarify)?.question ?: ""

        return ExecutionResult(
            spoken = question,
            status = "Нужно уточнение",
            handled = true
        )
    }
}

// Исполнитель неизвестных команд: честно отвечает, что не умеет.
class UnknownExecutor : ActionExecutor {

    override val id = "unknown"

    override fun canExecute(action: Action): Boolean {
        return action is Action.Unknown
    }

    override fun execute(action: Action): ExecutionResult {

        val raw = (action as? Action.Unknown)?.raw ?: ""

        return ExecutionResult(
            spoken = "Пока я не умею выполнять эту команду. Я услышал: $raw",
            status = "Команда не распознана",
            handled = true
        )
    }
}

// Исполнитель будильника: системный интент AlarmClock, разрешений не нужно.
// Интент открывает приложение будильника — говорим «подтверди».
class SetAlarmExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "set_alarm"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SetAlarm
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.SetAlarm) return ExecutionResult.NOT_HANDLED

        val intent = android.content.Intent(
            android.provider.AlarmClock.ACTION_SET_ALARM
        ).apply {
            putExtra(android.provider.AlarmClock.EXTRA_HOUR, action.hour)
            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, action.minute)
            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
        }

        val time = "%02d:%02d".format(action.hour, action.minute)

        return try {
            context.startActivity(intent)

            ExecutionResult(
                spoken = "Открыл будильник на $time, подтверди",
                status = "Будильник открыт на $time",
                handled = true
            )
        } catch (e: Exception) {
            ExecutionResult(
                spoken = "Не нашёл приложение будильника",
                status = "Будильник недоступен",
                handled = true
            )
        }
    }
}

// Исполнитель таймера: системный интент AlarmClock.ACTION_SET_TIMER.
class SetTimerExecutor(
    private val context: Context
) : ActionExecutor {

    override val id = "set_timer"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SetTimer
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.SetTimer) return ExecutionResult.NOT_HANDLED

        val intent = android.content.Intent(
            android.provider.AlarmClock.ACTION_SET_TIMER
        ).apply {
            putExtra(android.provider.AlarmClock.EXTRA_LENGTH, action.seconds.toInt())
            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, "БРАТ AI")
        }

        val human = if (action.seconds % 60 == 0L) {
            "${action.seconds / 60} ${pluralMinutes(action.seconds / 60)}"
        } else {
            "${action.seconds} секунд"
        }

        return try {
            context.startActivity(intent)

            ExecutionResult(
                spoken = "Запустил таймер на $human, подтверди",
                status = "Таймер на $human",
                handled = true
            )
        } catch (e: Exception) {
            ExecutionResult(
                spoken = "Не нашёл приложение таймера",
                status = "Таймер недоступен",
                handled = true
            )
        }
    }

    private fun pluralMinutes(count: Long): String {

        return when {
            count % 10L == 1L && count % 100L != 11L -> "минуту"
            count % 10L in 2..4 && count % 100L !in 12..14 -> "минуты"
            else -> "минут"
        }
    }
}

// Исполнитель «что мне пришло»: последние 5 уведомлений,
// с фильтром по приложению если задан.
class ReadNotificationsExecutor(
    private val store: NotificationStore,
    private val hasAccess: () -> Boolean
) : ActionExecutor {

    override val id = "read_notifications"

    override fun canExecute(action: Action): Boolean {
        return action is Action.ReadNotifications
    }

    override fun execute(action: Action): ExecutionResult {

        if (action !is Action.ReadNotifications) return ExecutionResult.NOT_HANDLED

        if (!hasAccess()) {
            return ExecutionResult(
                spoken = "Я не вижу уведомлений — дай доступ в настройках",
                status = "Нет доступа к уведомлениям",
                handled = true
            )
        }

        val items = if (action.appFilter != null) {
            store.byPackage(action.appFilter, 5)
        } else {
            store.recent(5)
        }

        if (items.isEmpty()) {
            return ExecutionResult(
                spoken = "Уведомлений пока не было",
                status = "Уведомлений нет",
                handled = true
            )
        }

        val spoken = items.joinToString(". ") { item ->
            describe(item)
        }

        val status = "Показал ${items.size} уведомлений"

        return ExecutionResult(spoken, status, true)
    }

    private fun describe(item: PhoneNotification): String {

        val time = java.text.SimpleDateFormat(
            "HH:mm",
            java.util.Locale.getDefault()
        ).format(java.util.Date(item.timestamp))

        val body = if (item.text.isBlank()) item.title else {
            item.title + " — " + item.text
        }

        return "${item.appName}: $body, $time"
    }
}

// Исполнитель «что важного»: важное за 12 часов, не более 5,
// если больше — «слишком много, покажу три».
class SummarizeUnreadExecutor(
    private val store: NotificationStore,
    private val hasAccess: () -> Boolean,
    private val favoriteContacts: () -> List<String>,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) : ActionExecutor {

    companion object {
        const val WINDOW_MS = 12L * 60 * 60 * 1000
        const val MAX_SHOWN = 5
        const val FALLBACK_SHOWN = 3
    }

    override val id = "summarize_unread"

    override fun canExecute(action: Action): Boolean {
        return action is Action.SummarizeUnread
    }

    override fun execute(action: Action): ExecutionResult {

        if (!hasAccess()) {
            return ExecutionResult(
                spoken = "Я не вижу уведомлений — дай доступ в настройках",
                status = "Нет доступа к уведомлениям",
                handled = true
            )
        }

        val since = nowMillis() - WINDOW_MS

        val important = store
            .recent(NotificationStore.LIMIT)
            .filter {
                it.timestamp >= since &&
                    NotificationParser.isImportant(it, favoriteContacts())
            }

        if (important.isEmpty()) {
            return ExecutionResult(
                spoken = "Важного ничего не было",
                status = "Важного нет",
                handled = true
            )
        }

        val tooMany = important.size > MAX_SHOWN

        val shown = if (tooMany) {
            important.take(FALLBACK_SHOWN)
        } else {
            important
        }

        val prefix = if (tooMany) "Слишком много, покажу три. " else ""

        val spoken = prefix + shown.joinToString(". ") { item ->
            describe(item)
        }

        return ExecutionResult(spoken, "Важных: ${important.size}", true)
    }

    private fun describe(item: PhoneNotification): String {

        val time = java.text.SimpleDateFormat(
            "HH:mm",
            java.util.Locale.getDefault()
        ).format(java.util.Date(item.timestamp))

        val body = if (item.text.isBlank()) item.title else {
            item.title + " — " + item.text
        }

        return "${item.appName}: $body, $time"
    }
}
