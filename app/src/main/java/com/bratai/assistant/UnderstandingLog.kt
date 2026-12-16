package com.bratai.assistant

// Журнал ошибок понимания: пара «фраза → что понял → что выполнил»
// и необязательная поправка пользователя. Всё на телефоне, никакой
// отправки наружу.

data class UnderstandingEntry(
    val id: Long,
    val phrase: String,
    val resolved: String,
    val confidence: String,
    val executed: String? = null,
    val timestamp: Long,
    val correction: String? = null
)

// Хранилище журнала: та же схема, что у памяти фактов.
interface LogStorage {
    fun read(): String?
    fun write(json: String)
}

class UnderstandingLog(
    private val storage: LogStorage
) {

    companion object {
        // 500 записей по ~200 байт это ~100 КБ — безопасно.
        const val LIMIT = 500
    }

    private val entries = ArrayList<UnderstandingEntry>()

    init {
        storage.read()?.let { saved ->
            entries.addAll(entriesFromJson(saved))
        }
    }

    // Пишем запись сразу после разбора фразы, возвращаем id для обновления.
    fun add(
        phrase: String,
        resolved: String,
        confidence: String
    ): Long {

        val id = (entries.maxOfOrNull { it.id } ?: 0L) + 1L

        entries.add(
            UnderstandingEntry(
                id = id,
                phrase = phrase,
                resolved = resolved,
                confidence = confidence,
                executed = null,
                timestamp = System.currentTimeMillis()
            )
        )

        trim()

        save()

        return id
    }

    // Обновляем запись после выполнения: какой исполнитель сработал.
    fun update(id: Long, executed: String?) {

        val index = entries.indexOfFirst { it.id == id }

        if (index < 0) return

        entries[index] = entries[index].copy(executed = executed)

        save()
    }

    // Сохраняем поправку «не то».
    fun setCorrection(id: Long, correction: String) {

        val index = entries.indexOfFirst { it.id == id }

        if (index < 0) return

        entries[index] = entries[index].copy(correction = correction)

        save()
    }

    // Все записи, свежие сверху.
    fun all(): List<UnderstandingEntry> {
        return entries.reversed()
    }

    // Фильтр «только с поправками».
    fun withCorrections(): List<UnderstandingEntry> {
        return entries.filter { it.correction != null }.reversed()
    }

    fun size(): Int {
        return entries.size
    }

    private fun trim() {
        while (entries.size > LIMIT) {
            entries.removeAt(0)
        }
    }

    private fun save() {
        storage.write(entriesToJson(entries))
    }
}

// Кодек журнала поверх общего JsonCodec: чтение с мягкой миграцией,
// битый JSON не роняет приложение.
internal fun entriesFromJson(json: String): List<UnderstandingEntry> {
    return try {
        JsonCodec.parseArray(json).map { item ->
            UnderstandingEntry(
                id = JsonCodec.long(item, "id"),
                phrase = JsonCodec.string(item, "phrase"),
                resolved = JsonCodec.string(item, "resolved"),
                confidence = JsonCodec.stringOr(item, "confidence", ""),
                executed = JsonCodec.stringOr(item, "executed", "").ifEmpty { null },
                timestamp = JsonCodec.long(item, "timestamp"),
                correction = JsonCodec.stringOr(item, "correction", "").ifEmpty { null }
            )
        }
    } catch (e: Exception) {
        emptyList()
    }
}

internal fun entriesToJson(entries: List<UnderstandingEntry>): String {
    return JsonCodec.writeArray(entries.map { entry ->
        linkedMapOf(
            "id" to JsonCodec.Field.Whole(entry.id),
            "phrase" to JsonCodec.Field.Text(entry.phrase),
            "resolved" to JsonCodec.Field.Text(entry.resolved),
            "confidence" to JsonCodec.Field.Text(entry.confidence),
            "executed" to JsonCodec.Field.Text(entry.executed ?: ""),
            "timestamp" to JsonCodec.Field.Whole(entry.timestamp),
            "correction" to JsonCodec.Field.Text(entry.correction ?: "")
        )
    })
}
