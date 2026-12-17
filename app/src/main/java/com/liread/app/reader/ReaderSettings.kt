package com.liread.app.reader

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue

/**
 * 阅读器外观设置，全部持久化到 SharedPreferences。
 */
data class ReaderSettings(
    val fontSize: Float = 18f,
    val fontKey: String = "sans",
    val bgColor: Int = 0xFFFFFFFF.toInt(),
    val textColor: Int = 0xFF232323.toInt(),
    val lineSpacing: Float = 1.7f,
    val ttsRate: Float = 1.0f,
    val ttsVolume: Float = 1.0f
) {

    data class Palette(val name: String, val bg: Int, val text: Int)

    fun typeface(): Typeface = when (fontKey) {
        FONT_SERIF -> Typeface.SERIF
        FONT_HEI -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        FONT_MONO -> Typeface.MONOSPACE
        else -> Typeface.DEFAULT
    }

    fun textSizePx(context: Context): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP, fontSize, context.resources.displayMetrics
    )

    fun save(context: Context) {
        prefs(context).edit()
            .putFloat(KEY_SIZE, fontSize)
            .putString(KEY_FONT, fontKey)
            .putInt(KEY_BG, bgColor)
            .putInt(KEY_TEXT, textColor)
            .putFloat(KEY_SPACING, lineSpacing)
            .putFloat(KEY_RATE, ttsRate)
            .putFloat(KEY_VOLUME, ttsVolume)
            .apply()
    }

    companion object {
        const val FONT_DEFAULT = "sans"
        const val FONT_SERIF = "serif"
        const val FONT_HEI = "hei"
        const val FONT_MONO = "mono"

        val FONT_OPTIONS = listOf(
            FONT_DEFAULT to "默认",
            FONT_SERIF to "宋体",
            FONT_HEI to "黑体",
            FONT_MONO to "等宽"
        )

        val THEME_PAPER = Palette("纸白", 0xFFFFFFFF.toInt(), 0xFF232323.toInt())
        val THEME_WARM = Palette("米黄", 0xFFF6EFDF.toInt(), 0xFF3B3226.toInt())
        val THEME_GREEN = Palette("护眼", 0xFFDCEBD8.toInt(), 0xFF23331F.toInt())
        val THEME_GRAY = Palette("浅灰", 0xFFEFF1F2.toInt(), 0xFF2A2D2E.toInt())
        val THEME_NIGHT = Palette("夜间", 0xFF14171A.toInt(), 0xFFC9CDD1.toInt())

        val PALETTES = listOf(THEME_PAPER, THEME_WARM, THEME_GREEN, THEME_GRAY, THEME_NIGHT)

        private const val PREF = "reader_prefs"
        private const val KEY_SIZE = "font_size"
        private const val KEY_FONT = "font_key"
        private const val KEY_BG = "bg_color"
        private const val KEY_TEXT = "text_color"
        private const val KEY_SPACING = "line_spacing"
        private const val KEY_RATE = "tts_rate"
        private const val KEY_VOLUME = "tts_volume"

        private fun prefs(context: Context) =
            context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

        fun load(context: Context): ReaderSettings {
            val p = prefs(context)
            return ReaderSettings(
                fontSize = p.getFloat(KEY_SIZE, 18f),
                fontKey = p.getString(KEY_FONT, FONT_DEFAULT) ?: FONT_DEFAULT,
                bgColor = p.getInt(KEY_BG, THEME_PAPER.bg),
                textColor = p.getInt(KEY_TEXT, THEME_PAPER.text),
                lineSpacing = p.getFloat(KEY_SPACING, 1.7f),
                ttsRate = p.getFloat(KEY_RATE, 1.0f),
                ttsVolume = p.getFloat(KEY_VOLUME, 1.0f)
            )
        }

        fun isNight(bgColor: Int): Boolean {
            val r = Color.red(bgColor)
            val g = Color.green(bgColor)
            val b = Color.blue(bgColor)
            return (r + g + b) / 3 < 80
        }
    }
}