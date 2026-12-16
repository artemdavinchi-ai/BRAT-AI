package com.bratai.assistant.speech

// Единый контракт распознавания: облачный и локальный движки
// взаимозаменяемы, MainActivity не знает, какой из них работает.
interface SpeechEngine {
    fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    )

    fun stop()

    fun isAvailable(): Boolean
}

// Единый контракт синтеза речи.
interface TtsEngine {
    fun speak(text: String, queueAdd: Boolean = false)
    fun stop()
    fun isReady(): Boolean
}

// Режимы распознавания: авто (локально без сети) / облако / офлайн.
enum class RecognitionMode {
    AUTO,
    CLOUD,
    OFFLINE;

    companion object {
        const val DEFAULT = 0

        fun fromNumber(value: Int): RecognitionMode {
            return entries.firstOrNull { it.ordinal == value } ?: AUTO
        }

        fun toNumber(mode: RecognitionMode): Int {
            return mode.ordinal
        }
    }
}

// Режимы голоса: системный / локальный.
enum class VoiceMode {
    SYSTEM,
    LOCAL;

    companion object {
        const val DEFAULT = 0

        fun fromNumber(value: Int): VoiceMode {
            return entries.firstOrNull { it.ordinal == value } ?: SYSTEM
        }

        fun toNumber(mode: VoiceMode): Int {
            return mode.ordinal
        }
    }
}

// Выбор движка по настройке и состоянию. Чистая логика — покрыта тестами.
object EngineSelector {

    sealed class Selection {
        object Cloud : Selection()
        object Offline : Selection()
        data class Error(val message: String) : Selection()
    }

    const val MODEL_NOT_READY = "локальная модель не скачана"

    fun select(
        mode: RecognitionMode,
        networkAvailable: Boolean,
        offlineReady: Boolean
    ): Selection {

        return when (mode) {

            RecognitionMode.CLOUD -> Selection.Cloud

            RecognitionMode.OFFLINE -> {
                if (offlineReady) {
                    Selection.Offline
                } else {
                    Selection.Error(MODEL_NOT_READY)
                }
            }

            RecognitionMode.AUTO -> {
                if (networkAvailable) {
                    Selection.Cloud
                } else if (offlineReady) {
                    Selection.Offline
                } else {
                    Selection.Error(MODEL_NOT_READY)
                }
            }
        }
    }
}
