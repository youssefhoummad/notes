package com.temzit.notes

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/** In-app language: Arabic (RTL, the default so existing installs look the same),
 *  English (LTR), or follow the system. Applied by wrapping every activity's base context. */
object Lang {
    const val AR = "ar"
    const val EN = "en"
    const val SYSTEM = "system"
    private const val KEY = "lang"

    /** Arabic with Western digits (0-9), as the app has always shown numbers. */
    private val ARABIC_LATIN: Locale = Locale.forLanguageTag("ar-u-nu-latn")

    fun pref(ctx: Context): String {
        val v = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(KEY, AR)
        return if (v == EN || v == SYSTEM) v else AR
    }

    fun set(ctx: Context, lang: String) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(KEY, lang).commit()
    }

    fun locale(ctx: Context): Locale = when (pref(ctx)) {
        EN -> Locale.ENGLISH
        SYSTEM -> {
            val sys = Resources.getSystem().configuration.locales[0]
            if (sys.language == "ar") ARABIC_LATIN else Locale.ENGLISH
        }
        else -> ARABIC_LATIN
    }

    fun wrap(base: Context): Context {
        val l = locale(base)
        // override ONLY locale + direction: copying the whole config would freeze
        // screen size/orientation and break rotation on tablets
        val c = Configuration()
        c.setLocale(l)
        c.setLayoutDirection(l)
        return base.createConfigurationContext(c)
    }

    fun isArabic(ctx: Context): Boolean = ctx.resources.configuration.locales[0].language == "ar"

    fun isRtl(ctx: Context): Boolean =
        ctx.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
}
