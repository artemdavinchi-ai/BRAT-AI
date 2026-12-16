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

// Кодек памяти: строки JSON для фактов и журнала изменений.
// Разбор и запись — общий JsonCodec; чтение старых форматов без падения.
internal object MemoryJson {

    fun factsFromJson(json: String): List<MemoryFact> {
        return try {
            JsonCodec.parseArray(json).map { item ->
                MemoryFact(
                    key = JsonCodec.string(item, "key"),
                    label = JsonCodec.string(item, "label"),
                    value = JsonCodec.string(item, "value"),
                    updatedAt = JsonCodec.long(item, "updatedAt"),
                    source = JsonCodec.stringOr(item, "source", ""),
                    confidence = floatOr(item, "confidence")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun historyFromJson(json: String): List<MemoryChange> {
        return try {
            JsonCodec.parseArray(json).map { item ->
                MemoryChange(
                    key = JsonCodec.string(item, "key"),
                    oldValue = JsonCodec.string(item, "oldValue"),
                    newValue = JsonCodec.string(item, "newValue"),
                    source = JsonCodec.stringOr(item, "source", ""),
                    at = JsonCodec.long(item, "at")
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun factsToJson(facts: Collection<MemoryFact>): String {
        return JsonCodec.writeArray(facts.map { fact ->
            linkedMapOf(
                "key" to JsonCodec.Field.Text(fact.key),
                "label" to JsonCodec.Field.Text(fact.label),
                "value" to JsonCodec.Field.Text(fact.value),
                "updatedAt" to JsonCodec.Field.Whole(fact.updatedAt),
                "source" to JsonCodec.Field.Text(fact.source),
                "confidence" to JsonCodec.Field.Text(confidenceToText(fact.confidence))
            )
        })
    }

    fun historyToJson(history: List<MemoryChange>): String {
        return JsonCodec.writeArray(history.map { change ->
            linkedMapOf(
                "key" to JsonCodec.Field.Text(change.key),
                "oldValue" to JsonCodec.Field.Text(change.oldValue),
                "newValue" to JsonCodec.Field.Text(change.newValue),
                "source" to JsonCodec.Field.Text(change.source),
                "at" to JsonCodec.Field.Whole(change.at)
            )
        })
    }

    private fun confidenceToText(value: Float): String {
        return if (value == 1f) "1.0" else value.toString()
    }

    private fun floatOr(item: Map<String, Any?>, name: String): Float {
        return when (val value = item[name]) {
            is Double -> value.toFloat()
            is Long -> value.toFloat()
            is String -> value.toFloatOrNull() ?: 1f
            else -> 1f
        }
    }
}
