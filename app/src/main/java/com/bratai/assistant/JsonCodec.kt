package com.bratai.assistant

// Минимальный JSON-кодек под структуру хранилищ BRAT: массив плоских
// объектов со строками и числами. Без org.json, чтобы логика
// тестировалась на JVM. Читает и старые форматы (миграция).
internal object JsonCodec {

    // Значение поля при записи: строка или целое число.
    sealed class Field {
        data class Text(val value: String) : Field()
        data class Whole(val value: Long) : Field()
    }

    fun parseArray(json: String): List<Map<String, Any?>> {
        return JsonParser(json).parseTop()
    }

    // Разбор одиночного объекта (ответы Vosk: {"text": "..."}).
    fun parseObject(json: String): Map<String, Any?> {
        return JsonParser(json).parseSingleObject()
    }

    fun writeArray(items: List<Map<String, Field>>): String {

        return items.joinToString(
            separator = ",",
            prefix = "[",
            postfix = "]"
        ) { item ->
            "{" + item.entries.joinToString(",") { (name, field) ->
                when (field) {
                    is Field.Text -> escape(name) + ":" + escape(field.value)
                    is Field.Whole -> escape(name) + ":" + field.value.toString()
                }
            } + "}"
        }
    }

    fun escape(text: String): String {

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

    // Читатели полей с мягкой миграцией старых форматов.
    fun string(item: Map<String, Any?>, name: String): String {
        return item[name] as? String
            ?: throw IllegalStateException("missing string field $name")
    }

    fun stringOr(item: Map<String, Any?>, name: String, fallback: String): String {
        return (item[name] as? String) ?: fallback
    }

    fun long(item: Map<String, Any?>, name: String): Long {
        return when (val value = item[name]) {
            is Long -> value
            is Double -> value.toLong()
            is String -> value.toLongOrNull() ?: 0L
            else -> 0L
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

        fun parseSingleObject(): Map<String, Any?> {

            skipWhitespace()

            val item = parseObject()
            skipWhitespace()

            return item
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
