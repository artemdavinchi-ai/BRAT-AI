package com.bratai.assistant

// Долгосрочная память BRAT: факты с происхождением.
// Файл специально без android-импортов: вся логика покрыта unit-тестами
// через интерфейс FactStorage, Android-реализация живёт в MemoryStorageAndroid.kt.

data class MemoryFact(
    val key: String,
    val label: String,
    val value: String,
    val updatedAt: Long,
    val source: String = "",
    val confidence: Float = 1f
)

// Одна запись журнала: факт менял значение.
data class MemoryChange(
    val key: String,
    val oldValue: String,
    val newValue: String,
    val source: String,
    val at: Long
)

// Хранилище отдаёт и принимает строку JSON; разбор — в MemoryJson.
interface FactStorage {
    fun read(): String?
    fun write(json: String)
    fun readHistory(): String?
    fun writeHistory(json: String)
}

class LongTermMemory(private val storage: FactStorage) {

    companion object {
        // 200 записей по ~120 байт это ~24 КБ — безопасно для SharedPreferences.
        const val HISTORY_LIMIT = 200
    }

    private val facts = LinkedHashMap<String, MemoryFact>()
    private val history = ArrayList<MemoryChange>()

    init {
        storage.read()?.let { saved ->
            MemoryJson.factsFromJson(saved).forEach { fact ->
                facts[fact.key] = fact
            }
        }
        storage.readHistory()?.let { saved ->
            history.addAll(MemoryJson.historyFromJson(saved))
        }
    }

    // Сохраняем новый факт или обновляем существующий.
    // Журнал пишется только когда значение реально изменилось.
    fun remember(
        key: String,
        label: String,
        value: String,
        source: String = "",
        confidence: Float = 1f
    ) {

        if (
            key.isBlank() ||
            label.isBlank() ||
            value.isBlank()
        ) return

        val trimmed = value.trim()
        val now = System.currentTimeMillis()
        val existing = facts[key]

        facts[key] = MemoryFact(
            key = key,
            label = label,
            value = trimmed,
            updatedAt = now,
            source = source,
            confidence = confidence
        )

        if (existing != null && existing.value != trimmed) {

            history.add(
                MemoryChange(
                    key = key,
                    oldValue = existing.value,
                    newValue = trimmed,
                    source = source,
                    at = now
                )
            )

            trimHistory()
            storage.writeHistory(MemoryJson.historyToJson(history))
        }

        storage.write(MemoryJson.factsToJson(facts.values))
    }

    // Получаем факт по ключу
    fun get(key: String): MemoryFact? {
        return facts[key]
    }

    // Получаем все сохранённые факты
    fun getAll(): List<MemoryFact> {
        return facts.values.sortedByDescending {
            it.updatedAt
        }
    }

    // История изменений факта, свежие сверху
    fun factHistory(key: String): List<MemoryChange> {
        return history.filter { it.key == key }.reversed()
    }

    // Удаляем конкретный факт (журнал остаётся — это история, а не данные)
    fun forget(key: String) {
        facts.remove(key)
        storage.write(MemoryJson.factsToJson(facts.values))
    }

    // Полностью очищаем долгосрочную память вместе с журналом
    fun clear() {
        facts.clear()
        history.clear()
        storage.write(MemoryJson.factsToJson(facts.values))
        storage.writeHistory(MemoryJson.historyToJson(history))
    }

    private fun trimHistory() {
        while (history.size > HISTORY_LIMIT) {
            history.removeAt(0)
        }
    }
}

// Минимальный JSON-кодек под структуру памяти: массив плоских объектов
// со строками и числами. Без org.json, чтобы логика тестировалась на JVM.
// Читает и старый формат (без source/confidence) — это миграция.
internal object MemoryJson {

    fun factsFromJson(json: String): List<MemoryFact> {
        return try {
            JsonParser(json).parseTop().map { item ->
                MemoryFact(
                    key = item.string("key"),
                    label = item.string("label"),
                    value = item.string("value"),
                    updatedAt = item.long("updatedAt"),
                    source = item.stringOr("source", ""),
                    confidence = item.floatOr("confidence", 1f)
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun historyFromJson(json: String): List<MemoryChange> {
        return try {
            JsonParser(json).parseTop().map { item ->
                MemoryChange(
                    key = item.string("key"),
                    oldValue = item.string("oldValue"),
                    newValue = item.string("newValue"),
                    source = item.stringOr("source", ""),
                    at = item.long("at")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun factsToJson(facts: Collection<MemoryFact>): String {
        return facts.joinToString(
            separator = ",",
            prefix = "[",
            postfix = "]"
        ) { fact ->
            "{" + listOf(
                "\"key\":" + jsonString(fact.key),
                "\"label\":" + jsonString(fact.label),
                "\"value\":" + jsonString(fact.value),
                "\"updatedAt\":" + fact.updatedAt.toString(),
                "\"source\":" + jsonString(fact.source),
                "\"confidence\":" + jsonFloat(fact.confidence)
            ).joinToString(",") + "}"
        }
    }

    fun historyToJson(history: List<MemoryChange>): String {
        return history.joinToString(
            separator = ",",
            prefix = "[",
            postfix = "]"
        ) { change ->
            "{" + listOf(
                "\"key\":" + jsonString(change.key),
                "\"oldValue\":" + jsonString(change.oldValue),
                "\"newValue\":" + jsonString(change.newValue),
                "\"source\":" + jsonString(change.source),
                "\"at\":" + change.at.toString()
            ).joinToString(",") + "}"
        }
    }

    private fun jsonString(text: String): String {

        val builder = StringBuilder(text.length + 2)
        builder.append('"')

        text.forEach { char ->
            when (char) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                else -> {
                    if (char < ' ') {
                        builder.append("\\u")
                        builder.append(char.code.toString(16).padStart(4, '0'))
                    } else {
                        builder.append(char)
                    }
                }
            }
        }

        builder.append('"')
        return builder.toString()
    }

    private fun jsonFloat(value: Float): String {
        return if (value == 1f) {
            "1.0"
        } else {
            value.toString()
        }
    }

    private fun Map<String, Any?>.string(name: String): String {
        val value = this[name] as? String
            ?: throw IllegalStateException("missing string field $name")
        return value
    }

    private fun Map<String, Any?>.stringOr(name: String, fallback: String): String {
        return (this[name] as? String) ?: fallback
    }

    private fun Map<String, Any?>.long(name: String): Long {
        return when (val value = this[name]) {
            is Long -> value
            is Double -> value.toLong()
            is String -> value.toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    private fun Map<String, Any?>.floatOr(name: String, fallback: Float): Float {
        return when (val value = this[name]) {
            is Double -> value.toFloat()
            is Long -> value.toFloat()
            is String -> value.toFloatOrNull() ?: fallback
            else -> fallback
        }
    }

    private class JsonParser(private val text: String) {

        private var pos = 0

        fun parseTop(): List<Map<String, Any?>> {

            skipWhitespace()
            expect('[')

            val items = ArrayList<Map<String, Any?>>()
            skipWhitespace()

            if (peek() == ']') {
                pos++
                return items
            }

            while (true) {

                items.add(parseObject())
                skipWhitespace()

                val char = next()
                if (char == ']') return items
                if (char != ',') fail("ожидается , или ]")
            }
        }

        private fun parseObject(): Map<String, Any?> {

            skipWhitespace()
            expect('{')

            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()

            if (peek() == '}') {
                pos++
                return map
            }

            while (true) {

                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                map[key] = parseValue()
                skipWhitespace()

                val char = next()
                if (char == '}') return map
                if (char != ',') fail("ожидается , или }")
            }
        }

        private fun parseValue(): Any? {

            return when (peek()) {
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseString(): String {

            expect('"')
            val builder = StringBuilder()

            while (true) {

                val char = text[pos++]

                when {
                    char == '"' -> return builder.toString()
                    char == '\\' -> appendEscape(builder)
                    else -> builder.append(char)
                }
            }
        }

        private fun appendEscape(builder: StringBuilder) {

            val char = text[pos++]

            when (char) {
                '"' -> builder.append('"')
                '\\' -> builder.append('\\')
                '/' -> builder.append('/')
                'b' -> builder.append('\b')
                'f' -> builder.append('\u000C')
                'n' -> builder.append('\n')
                'r' -> builder.append('\r')
                't' -> builder.append('\t')
                'u' -> {
                    val hex = text.substring(pos, pos + 4)
                    pos += 4
                    builder.append(hex.toInt(16).toChar())
                }
                else -> fail("неизвестный escape \\$char")
            }
        }

        private fun parseNumber(): Any {

            val start = pos

            while (pos < text.length && text[pos] in "-+.eE0123456789") {
                pos++
            }

            val raw = text.substring(start, pos)

            if (raw.isEmpty()) fail("ожидалось число")

            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: fail("не число: $raw")
        }

        private fun parseBoolean(): Any {

            return when {
                text.startsWith("true", pos) -> { pos += 4; true }
                text.startsWith("false", pos) -> { pos += 5; false }
                else -> fail("ожидалось true/false")
            }
        }

        private fun parseNull(): Any? {

            if (!text.startsWith("null", pos)) fail("ожидалось null")
            pos += 4
            return null
        }

        private fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\n\r") {
                pos++
            }
        }

        private fun peek(): Char {
            if (pos >= text.length) fail("неожиданный конец")
            return text[pos]
        }

        private fun next(): Char {
            if (pos >= text.length) fail("неожиданный конец")
            return text[pos++]
        }

        private fun expect(expected: Char) {
            val char = next()
            if (char != expected) fail("ожидался $expected, найден $char")
        }

        private fun fail(message: String): Nothing {
            throw IllegalStateException("$message (позиция $pos)")
        }
    }
}
