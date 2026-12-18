package com.bratai.assistant

import android.content.Context
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText

/** Boundary around the native Piper phonemizer so runtime wiring is JVM-testable. */
interface PiperPhonemizer {
    fun initialize()
    fun phonemize(text: String, voice: String): Array<IntArray>
}

/** Android implementation backed by the pinned Piper Phonemize AAR. */
class AndroidPiperPhonemizer(context: Context) : PiperPhonemizer {
    private val appContext = context.applicationContext
    private val initializationLock = Any()

    @Volatile
    private var initialized = false

    override fun initialize() {
        if (initialized) return

        synchronized(initializationLock) {
            if (initialized) return
            // The upstream Android AAR extracts its bundled espeak-ng-data
            // into app-private storage and initializes the native library.
            piperPhonemizeInitialize(appContext)
            initialized = true
        }
    }

    override fun phonemize(text: String, voice: String): Array<IntArray> {
        require(text.isNotBlank()) { "Text must not be blank" }
        require(voice.isNotBlank()) { "Phonemizer voice must not be blank" }
        initialize()

        val result = piperPhonemizeText(text, voice)
            ?: throw IllegalStateException("Piper phonemization failed")

        return try {
            Array(result.numSentences) { sentenceIndex ->
                result.getPhonemes(sentenceIndex)
            }.filter { it.isNotEmpty() }.toTypedArray()
        } finally {
            result.close()
        }
    }
}
