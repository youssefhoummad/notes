package com.temzit.notes

import android.content.Context
import android.content.res.Configuration
import androidx.core.content.ContextCompat

/** Resolves per-note theme colors for the editor and the note cards. */
object ThemeColors {
    fun isNight(ctx: Context): Boolean =
        ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES

    /** Theme background, or defaultBg for the default theme. Dark mode uses the
     *  theme's own dark value directly (his palette ships one per theme). */
    fun bgColor(ctx: Context, theme: Int, defaultBg: Int): Int {
        if (theme == Themes.DEFAULT) return defaultBg
        val t = Themes.of(theme)
        return if (isNight(ctx)) t.bgDark else t.bg
    }

    // his text colors on themed surfaces; the default theme keeps the app colors
    fun textPrimary(ctx: Context, theme: Int): Int =
        if (theme == Themes.DEFAULT) ContextCompat.getColor(ctx, R.color.text_main)
        else if (isNight(ctx)) 0xFFEAE7E0.toInt() else 0xFF292929.toInt()

    fun textSecondary(ctx: Context, theme: Int): Int =
        if (theme == Themes.DEFAULT) ContextCompat.getColor(ctx, R.color.text_secondary)
        else if (isNight(ctx)) 0xFFAAA69E.toInt() else 0xFF77736D.toInt()

    fun textFaint(ctx: Context, theme: Int): Int =
        if (theme == Themes.DEFAULT) ContextCompat.getColor(ctx, R.color.text_faint)
        else if (isNight(ctx)) 0xFF858178.toInt() else 0xFF99948B.toInt()
}
