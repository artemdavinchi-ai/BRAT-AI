package com.bratai.assistant

import android.content.Context
import android.graphics.Color

internal data class OrbPalette(
    val core: Int,
    val light: Int,
    val deep: Int,
    val membrane: Int,
    val particle: Int,
    val accent: Int
)

internal object GlassPalette {
    private val schemes = listOf(
        intArrayOf(0xFF55DDE0.toInt(),0xFFB7FFFF.toInt(),0xFF176B83.toInt(),0x8855DDE0.toInt(),0xFFB7FFFF.toInt(),0xFF8A9BFF.toInt()),
        intArrayOf(0xFF70A7FF.toInt(),0xFFD8E8FF.toInt(),0xFF294B91.toInt(),0x8870A7FF.toInt(),0xFFE5F1FF.toInt(),0xFFB18CFF.toInt()),
        intArrayOf(0xFF8B8CFF.toInt(),0xFFE0D9FF.toInt(),0xFF48418E.toInt(),0x888B8CFF.toInt(),0xFFE6DEFF.toInt(),0xFF65DCEB.toInt()),
        intArrayOf(0xFF62D6C5.toInt(),0xFFD5FFF2.toInt(),0xFF1E756E.toInt(),0x8862D6C5.toInt(),0xFFD5FFF2.toInt(),0xFF8AAEFF.toInt()),
        intArrayOf(0xFF75C8FF.toInt(),0xFFE0F7FF.toInt(),0xFF235C8C.toInt(),0x8875C8FF.toInt(),0xFFE0F7FF.toInt(),0xFF8DE5D2.toInt()),
        intArrayOf(0xFFA18BFF.toInt(),0xFFE9E0FF.toInt(),0xFF55418B.toInt(),0x88A18BFF.toInt(),0xFFE9E0FF.toInt(),0xFF6ED9E7.toInt()),
        intArrayOf(0xFF4ECBCB.toInt(),0xFFC9FFFF.toInt(),0xFF145C6B.toInt(),0x884ECBCB.toInt(),0xFFC9FFFF.toInt(),0xFF9DABFF.toInt()),
        intArrayOf(0xFF8DBBFF.toInt(),0xFFE8F1FF.toInt(),0xFF3B5794.toInt(),0x888DBBFF.toInt(),0xFFE8F1FF.toInt(),0xFFB5A0FF.toInt()),
        intArrayOf(0xFF6BE0D0.toInt(),0xFFDFFFF9.toInt(),0xFF286D73.toInt(),0x886BE0D0.toInt(),0xFFDFFFF9.toInt(),0xFF9F9CFF.toInt()),
        intArrayOf(0xFF91A9FF.toInt(),0xFFE7EAFF.toInt(),0xFF3C4F91.toInt(),0x8891A9FF.toInt(),0xFFE7EAFF.toInt(),0xFF63D6E8.toInt()),
        intArrayOf(0xFF55C8E8.toInt(),0xFFD8F8FF.toInt(),0xFF205D83.toInt(),0x8855C8E8.toInt(),0xFFD8F8FF.toInt(),0xFF9A8DFF.toInt()),
        intArrayOf(0xFF7AD7B8.toInt(),0xFFE0FFF0.toInt(),0xFF286A5C.toInt(),0x887AD7B8.toInt(),0xFFE0FFF0.toInt(),0xFF8CB8FF.toInt()),
        intArrayOf(0xFF9A9BFF.toInt(),0xFFEDEBFF.toInt(),0xFF4A478A.toInt(),0x889A9BFF.toInt(),0xFFEDEBFF.toInt(),0xFF69DDE0.toInt()),
        intArrayOf(0xFF5CCFD9.toInt(),0xFFD9FFFF.toInt(),0xFF1E6478.toInt(),0x885CCFD9.toInt(),0xFFD9FFFF.toInt(),0xFFB09AFF.toInt()),
        intArrayOf(0xFF78B8FF.toInt(),0xFFE0F0FF.toInt(),0xFF315C91.toInt(),0x8878B8FF.toInt(),0xFFE0F0FF.toInt(),0xFF75E2D3.toInt()),
        intArrayOf(0xFF76D3E5.toInt(),0xFFE2FCFF.toInt(),0xFF285F85.toInt(),0x8876D3E5.toInt(),0xFFE2FCFF.toInt(),0xFFB09CFF.toInt()),
        intArrayOf(0xFF8CC7D9.toInt(),0xFFE8FAFF.toInt(),0xFF345D78.toInt(),0x888CC7D9.toInt(),0xFFE8FAFF.toInt(),0xFF9E9EFF.toInt()),
        intArrayOf(0xFF70D7C8.toInt(),0xFFDFFFF9.toInt(),0xFF245F68.toInt(),0x8870D7C8.toInt(),0xFFDFFFF9.toInt(),0xFF9F9BFF.toInt()),
        intArrayOf(0xFF8BAEFF.toInt(),0xFFE5EEFF.toInt(),0xFF344D88.toInt(),0x888BAEFF.toInt(),0xFFE5EEFF.toInt(),0xFF69DCD5.toInt()),
        intArrayOf(0xFF65CFEA.toInt(),0xFFDEFAFF.toInt(),0xFF235C80.toInt(),0x8865CFEA.toInt(),0xFFDEFAFF.toInt(),0xFFAA91FF.toInt())
    )
    fun load(context: Context): OrbPalette {
        val prefs = context.getSharedPreferences("brat_glass_palette", Context.MODE_PRIVATE)
        val index = prefs.getInt("scheme", -1).let {
            if (it in schemes.indices) it else (System.currentTimeMillis() % schemes.size).toInt()
        }
        if (!prefs.contains("scheme")) prefs.edit().putInt("scheme", index).apply()
        val c = schemes[index]
        return OrbPalette(c[0], c[1], c[2], c[3], c[4], c[5])
    }
}