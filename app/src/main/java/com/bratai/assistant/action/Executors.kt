package com.bratai.assistant.action

import android.content.Context
import com.bratai.assistant.AppTarget
import com.bratai.assistant.MusicAction
import com.bratai.assistant.MusicController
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
