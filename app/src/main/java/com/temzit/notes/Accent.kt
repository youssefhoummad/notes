package com.temzit.notes

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import androidx.core.graphics.ColorUtils
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat

/** The app-wide accent: chosen in settings (orange by default), applied to the
 *  + button, links, selected chips, sliders, check marks, selection highlight
 *  and dialog buttons. */
object Accent {
    const val ORANGE = "orange"
    const val BLUE = "blue"
    const val TURQUOISE = "turquoise"
    const val CORAL = "coral"
    const val WOOD = "wood"
    const val CHARCOAL = "charcoal"

    val ALL = listOf(ORANGE, BLUE, TURQUOISE, CORAL, WOOD, CHARCOAL)

    private val COLORS = mapOf(
        ORANGE to 0xFFFFB300.toInt(),
        BLUE to 0xFF4A78E8.toInt(),
        TURQUOISE to 0xFF20B89A.toInt(),
        CORAL to 0xFFF08080.toInt(),
        WOOD to 0xFFA87950.toInt(),
        CHARCOAL to 0xFF252525.toInt())

    fun name(ctx: Context): String =
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("accent", ORANGE) ?: ORANGE

    fun color(name: String): Int = COLORS[name] ?: COLORS.getValue(ORANGE)

    fun current(ctx: Context): Int = color(name(ctx))

    /** readable text/icon color drawn ON the accent: white on the dark accents
     *  (charcoal, blue, wood), near-black on the light ones */
    fun on(color: Int): Int {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        val lum = 0.2126 * lin(Color.red(color)) + 0.7152 * lin(Color.green(color)) + 0.0722 * lin(Color.blue(color))
        return if (lum < 0.30) Color.WHITE else 0xFF1A1A1A.toInt()
    }

    fun onAccent(ctx: Context): Int = on(current(ctx))

    /** translucent accent for the text-selection highlight */
    fun highlight(ctx: Context): Int {
        val c = current(ctx)
        return Color.argb(90, Color.red(c), Color.green(c), Color.blue(c))
    }

    /** accent lifted until it reads on the given background — links only:
     *  charcoal on a dark editor would be invisible, everything else passes
     *  through unchanged (contrast already clears 3:1) */
    fun forLinks(ctx: Context, bg: Int): Int {
        var c = current(ctx)
        var guard = 0
        while (ColorUtils.calculateContrast(c, bg) < 3.0 && guard < 12) {
            c = ColorUtils.blendARGB(c, Color.WHITE, 0.25f)
            guard++
        }
        return c
    }

    /** checkbox tint: accent when checked, neutral gray when not */
    fun checkboxTint(ctx: Context): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(current(ctx), 0xFFC3C8CF.toInt()))

    /** selected chip = filled accent with readable text; unselected = neutral */
    fun styleChip(tv: TextView, active: Boolean) {
        val ctx = tv.context
        if (active) {
            val d = ContextCompat.getDrawable(ctx, R.drawable.chip_bg_accent)!!.mutate()
            d.setTint(current(ctx))
            tv.background = d
            tv.setTextColor(onAccent(ctx))
        } else {
            tv.setBackgroundResource(R.drawable.chip_bg)
            tv.setTextColor(ContextCompat.getColor(ctx, R.color.chip_text))
        }
    }

    /** alert dialog buttons follow the accent (call after show()) */
    fun tintDialog(d: AlertDialog) {
        val c = current(d.context)
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(c)
        d.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(c)
        d.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(c)
    }
}
