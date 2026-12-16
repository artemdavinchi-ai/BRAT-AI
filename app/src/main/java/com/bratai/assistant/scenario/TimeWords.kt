package com.bratai.assistant.scenario

import com.bratai.assistant.AssistantCommand
import java.util.Locale

// Разбор времени словами и цифрами — таблица в одном месте.
// «семь» → 7:00, «семь тридцать» → 7:30, «7:30» → 7:30.
// Только цифры и слова, никаких моделей.
object TimeWords {

    private val hourWords = mapOf(
        "час" to 1,
        "один" to 1,
        "два" to 2,
        "две" to 2,
        "три" to 3,
        "четыре" to 4,
        "пять" to 5,
        "шесть" to 6,
        "семь" to 7,
        "восемь" to 8,
        "девять" to 9,
        "десять" to 10,
        "одиннадцать" to 11,
        "двенадцать" to 12
    )

    // Составные минуты проверяем раньше одиночных.
    private val minuteWords = listOf(
        "двадцать пять" to 25,
        "сорок пять" to 45,
        "пятьдесят пять" to 55,
        "пятьдесят" to 50,
        "сорок" to 40,
        "тридцать" to 30,
        "двадцать" to 20,
        "пятнадцать" to 15,
        "десять" to 10,
        "пять" to 5
    )

    private val fillerWords = setOf(
        "утра",
        "вечера",
        "дня",
        "ночи",
        "минут",
        "минуты",
        "минуту"
    )

    // Будильник: «поставь будильник на семь», «будильник на 7:30».
    fun parseAlarm(phrase: String): AssistantCommand.SetAlarm? {

        val text = normalize(phrase)

        if (!text.contains("будильник")) return null

        val timePart = afterMarker(text, "будильник на")
            ?: afterMarker(text, "будильник")
            ?: return null

        val time = parseClockTime(timePart) ?: return null

        return AssistantCommand.SetAlarm(time.first, time.second)
    }

    // Таймер: «поставь таймер на пять минут», «таймер на 30 секунд».
    fun parseTimer(phrase: String): AssistantCommand.SetTimer? {

        val text = normalize(phrase)

        if (!text.contains("таймер")) return null

        val durationPart = afterMarker(text, "таймер на")
            ?: afterMarker(text, "таймер")
            ?: return null

        val seconds = parseDuration(durationPart) ?: return null

        return AssistantCommand.SetTimer(seconds)
    }

    // Время по часам: час (слово или цифра), потом минуты (необязательно).
    fun parseClockTime(text: String): Pair<Int, Int>? {

        val tokens = prepareTokens(text).filterNot { it in prepositions }

        if (tokens.isEmpty()) return null

        val hour = hourFromToken(tokens[0]) ?: return null

        val rest = tokens.drop(1)
            .filterNot { it in fillerWords }
            .joinToString(" ")

        val minute = minuteFromText(rest) ?: 0

        if (hour !in 0..23 || minute !in 0..59) return null

        return hour to minute
    }

    // Длительность: «пять минут», «30 секунд», «час».
    fun parseDuration(text: String): Long? {

        val tokens = prepareTokens(text).filterNot { it in prepositions }

        if (tokens.isEmpty()) return null

        var seconds = 0L
        var found = false

        var index = 0

        while (index < tokens.size) {

            val token = tokens[index]

            // Сначала голые единицы: «час», «минуту», «секунд» без числа.
            when {
                token == "час" || token == "часа" || token == "часов" -> {
                    seconds += 3600
                    found = true
                    index++
                    continue
                }

                token.startsWith("минут") -> {
                    seconds += 60
                    found = true
                    index++
                    continue
                }

                token.startsWith("секунд") -> {
                    seconds += 1
                    found = true
                    index++
                    continue
                }
            }

            val value = token.toIntOrNull()?.toLong() ?: wordNumber(token)

            if (value != null) {

                // Ищем единицу измерения рядом.
                val unit = tokens.getOrNull(index + 1)

                when {
                    unit?.startsWith("секунд") == true -> {
                        seconds += value
                        found = true
                        index += 2
                        continue
                    }

                    unit?.startsWith("минут") == true -> {
                        seconds += value * 60
                        found = true
                        index += 2
                        continue
                    }

                    unit == "час" || unit == "часа" || unit == "часов" -> {
                        seconds += value * 3600
                        found = true
                        index += 2
                        continue
                    }

                    // Число без единицы — если это единственный токен,
                    // считаем минутами для «таймер на 10».
                    tokens.size == 1 -> {
                        seconds += value * 60
                        found = true
                        index++
                        continue
                    }

                    else -> index++
                }
            } else {
                index++
            }
        }

        return if (found && seconds > 0) seconds else null
    }

    private val prepositions = setOf("на", "в", "во", "через")

    private fun prepareTokens(text: String): List<String> {
        return text
            .replace(":", " ")
            .replace(".", " ")
            .replace(",", " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    }

    private fun hourFromToken(token: String): Int? {

        token.toIntOrNull()?.let { value ->
            return if (value in 0..23) value else null
        }

        return hourWords[token]
    }

    private fun wordNumber(token: String): Long? {
        return hourWords[token]?.toLong()
    }

    private fun minuteFromText(text: String): Int? {

        val trimmed = text.trim()

        if (trimmed.isEmpty()) return null

        // Сначала цифры.
        val digits = trimmed.split(" ").firstOrNull { it.toIntOrNull() != null }

        digits?.let { value ->
            val minute = value.toIntOrNull() ?: return null
            return if (minute in 0..59) minute else null
        }

        // Потом слова, составные раньше одиночных.
        for ((phrase, minute) in minuteWords) {
            if (trimmed.contains(phrase)) {
                return minute
            }
        }

        return null
    }

    private fun afterMarker(text: String, marker: String): String? {

        val index = text.indexOf(marker)

        if (index < 0) return null

        val rest = text.substring(index + marker.length).trim()

        return rest.ifEmpty { null }
    }

    private fun normalize(phrase: String): String {
        return phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s:]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()
    }
}

// Команды будильника и таймера — отдельный строгий разбор,
// CommandParser и IntentResolver не трогаем.
object AlarmCommandParser {

    fun parse(phrase: String): AssistantCommand? {

        TimeWords.parseAlarm(phrase)?.let { return it }
        TimeWords.parseTimer(phrase)?.let { return it }

        return null
    }
}
