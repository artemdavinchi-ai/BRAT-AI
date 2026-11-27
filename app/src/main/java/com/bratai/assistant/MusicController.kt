
package com.bratai.assistant

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent

class MusicController(context: Context) {

    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun play() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    fun pause() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
    }

    fun stop() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_STOP)
    }

    fun next() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    private fun sendMediaKey(keyCode: Int) {

        val down = KeyEvent(
            KeyEvent.ACTION_DOWN,
            keyCode
        )

        val up = KeyEvent(
            KeyEvent.ACTION_UP,
            keyCode
        )

        audioManager.dispatchMediaKeyEvent(down)
        audioManager.dispatchMediaKeyEvent(up)
    }
}
