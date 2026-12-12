package com.temzit.notes

import android.content.Context

/** How the notes list is drawn: the card grid (his current look, the default)
 *  or a one-per-row list. */
object ViewMode {
    const val GRID = "grid"
    const val LIST = "list"

    fun get(c: Context): String {
        val v = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("viewmode", GRID) ?: GRID
        return if (v == LIST) LIST else GRID
    }

    fun set(c: Context, mode: String) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putString("viewmode", if (mode == LIST) LIST else GRID).apply()
    }

    fun isList(c: Context): Boolean = get(c) == LIST
}
