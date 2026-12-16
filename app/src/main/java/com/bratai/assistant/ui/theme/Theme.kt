package com.bratai.assistant.ui.theme

import android.graphics.Color

// Тема главного экрана в одном файле. Все цвета — константы,
// чтобы другие экраны брали их отсюда и не разъезжались.
object Theme {

    const val BG = 0xFF0A0B0D.toInt()

    const val TEXT = 0xFFF2F4F7.toInt()
    const val TEXT_SECONDARY = 0xFF8B939F.toInt()
    const val TEXT_MUTED = 0xFF67707C.toInt()
    const val TEXT_TILE = 0xFFDFE4EA.toInt()
    const val TEXT_ON_ACCENT = 0xFF1A1207.toInt()
    const val TEXT_SEGMENT_ACTIVE = 0xFFF0DCC0.toInt()

    const val ACCENT = 0xFFC8A06A.toInt()
    const val ACCENT_DEEP = 0xFF8F6C3F.toInt()
    const val SUCCESS = 0xFF54D38A.toInt()
    const val ERROR = 0xFFD3524E.toInt()

    const val ORB_LIGHT = 0xFFFFF0D7.toInt()
    const val ORB_MID = 0xFF785830.toInt()
    const val ORB_BASE_IN = 0xFF1A1C21.toInt()
    const val ORB_BASE_OUT = 0xFF0D0F12.toInt()
    const val ORB_COOL = 0xFF5A8CC8.toInt()
    const val ORB_CENTER_BG = 0x8E0C0D10.toInt() // rgba(12,13,16,.55)
    const val ORB_CENTER_STROKE = 0x38FFEBD2.toInt() // rgba(255,235,210,.22)
    const val ORB_MIC = 0xFFFFE9CF.toInt()

    fun accent(alpha: Int): Int = applyAlpha(ACCENT, alpha)

    fun deep(alpha: Int): Int = applyAlpha(ACCENT_DEEP, alpha)

    fun white(alpha: Int): Int = applyAlpha(Color.WHITE, alpha)

    fun cool(alpha: Int): Int = applyAlpha(ORB_COOL, alpha)

    fun warm(alpha: Int): Int = applyAlpha(0xFFE1C89A.toInt(), alpha)

    // alpha 0..255
    private fun applyAlpha(color: Int, alpha: Int): Int {
        return (color and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
    }
}
