
package com.bratai.assistant

import java.util.Locale

sealed class ConversationResponse {

    data class Resolved(
        val command: AssistantCommand
    ) : ConversationResponse()

    data class AskAgain(
        val question: String
    ) : ConversationResponse()

    object Cancelled : ConversationResponse()
}

class ConversationManager {

    private enum class PendingDialog {
        MUSIC_CONFLICT
    }

    private var pendingDialog: PendingDialog? = null

    private val musicQuestion =
        "Ты хочешь включить музыку или поставить её на паузу?"

    fun startMusicClarification() {
        pendingDialog = PendingDialog.MUSIC_CONFLICT
    }

    fun hasPendingDialog(): Boolean {
        return pendingDialog != null
    }

    fun handleReply(phrase: String): ConversationResponse? {

        if (pendingDialog == null) {
            return null
        }

        val text = phrase
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("брат ")
            .trim()

        if (text.isBlank()) {
            return ConversationResponse.AskAgain(musicQuestion)
        }

        // Отмена текущего диалога
        if (text.contains("отмена") ||
            text.contains("не надо") ||
            text.contains("отбой") ||
            text.contains("забудь")) {

            pendingDialog = null
            return ConversationResponse.Cancelled
        }

        val wantsPause =
            text.contains("пауз") ||
            text.contains("останов") ||
            text.contains("приостанов")

        val wantsPlay =
            text.contains("включ") ||
            text.contains("запуст") ||
            text.contains("играй") ||
            text.contains("продолж") ||
            text.contains("возобнов")

        // Если ответ снова неоднозначный
        if (wantsPause && wantsPlay) {
            return ConversationResponse.AskAgain(musicQuestion)
        }

        // Ответ: поставить на паузу
        if (wantsPause) {
            pendingDialog = null

            return ConversationResponse.Resolved(
                AssistantCommand.MusicControl(
                    MusicAction.PAUSE
                )
            )
        }

        // Ответ: включить музыку
        if (wantsPlay) {
            pendingDialog = null

            return ConversationResponse.Resolved(
                AssistantCommand.MusicControl(
                    MusicAction.PLAY
                )
            )
        }

        // Не удалось понять ответ — продолжаем диалог
        return ConversationResponse.AskAgain(musicQuestion)
    }

    fun clear() {
        pendingDialog = null
    }
}
