package com.temzit.notes

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Launcher icon variants: one activity-alias per accent (see the manifest).
 *  Switching enables the chosen alias FIRST and only then disables the rest,
 *  so the launcher never sees zero icons. */
object IconSwitch {

    private val COMPONENTS = mapOf(
        Accent.ORANGE to ".icon.AliasOrange",
        Accent.BLUE to ".icon.AliasBlue",
        Accent.TURQUOISE to ".icon.AliasTurquoise",
        Accent.CORAL to ".icon.AliasCoral",
        Accent.WOOD to ".icon.AliasWood",
        Accent.CHARCOAL to ".icon.AliasCharcoal")

    fun current(ctx: Context): String =
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("icon", Accent.ORANGE) ?: Accent.ORANGE

    fun apply(ctx: Context, name: String) {
        val pm = ctx.packageManager
        val chosen = COMPONENTS[name] ?: COMPONENTS.getValue(Accent.ORANGE)
        fun component(c: String) = ComponentName(ctx.packageName, ctx.packageName + c)
        // DONT_KILL_APP keeps the app alive; the launcher may need a moment
        // (or a refresh) to show the new icon - the settings row says so.
        pm.setComponentEnabledSetting(component(chosen),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP)
        COMPONENTS.forEach { (_, comp) ->
            if (comp != chosen) pm.setComponentEnabledSetting(component(comp),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP)
        }
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("icon", name).apply()
    }
}
