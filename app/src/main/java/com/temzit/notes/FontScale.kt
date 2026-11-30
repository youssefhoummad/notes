package com.temzit.notes

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import java.io.File

object FontScale {
    const val FONT_DEFAULT = "default"
    const val FONT_SERIF = "serif"
    const val FONT_MONO = "monospace"
    const val FONT_FILE = "file"

    private const val CUSTOM_FONT_FILE = "custom_font.bin"

    const val PCT_MIN = 60
    const val PCT_MAX = 160
    const val PCT_DEFAULT = 100

    /** Font size as a percent of the base size (60..160). Migrates the old 0/1/2 levels. */
    fun percent(c: Context): Int {
        val v = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("fontsize", PCT_DEFAULT)
        if (v in PCT_MIN..PCT_MAX) return v
        return when (v) { 0 -> 82; 2 -> 118; else -> PCT_DEFAULT }  // old small/medium/large
    }

    fun fontName(c: Context): String =
        c.getSharedPreferences("settings", Context.MODE_PRIVATE).getString("font", FONT_DEFAULT) ?: FONT_DEFAULT

    /** Key that changes whenever text appearance should be rebuilt. */
    fun appearanceKey(c: Context): String {
        val f = fontName(c)
        val mtime = if (f == FONT_FILE) File(c.filesDir, CUSTOM_FONT_FILE).lastModified() else 0L
        return "${percent(c)}|$f|$mtime"
    }

    private fun scaled(c: Context, base: Float): Float = base * percent(c) / 100f

    fun body(c: Context): Float = scaled(c, 17f)
    fun cardTitle(c: Context): Float = scaled(c, 18.5f)
    fun cardPreview(c: Context): Float = scaled(c, 15.5f)
    fun headingDelta(level: Int): Float = when (level) { 1 -> 7f; 2 -> 5f; 3 -> 3.5f; else -> 0f }

    @Volatile private var cachedFace: Typeface? = null
    @Volatile private var cachedKey: String = ""

    /** The chosen typeface, or null for the system default. */
    fun typeface(c: Context): Typeface? {
        return when (fontName(c)) {
            FONT_SERIF -> Typeface.SERIF
            FONT_MONO -> Typeface.MONOSPACE
            FONT_FILE -> {
                val f = File(c.filesDir, CUSTOM_FONT_FILE)
                val key = "${f.lastModified()}_${f.length()}"
                if (cachedKey != key) {
                    cachedFace = try { Typeface.createFromFile(f) } catch (_: Exception) { null }
                    cachedKey = key
                }
                cachedFace
            }
            else -> null
        }
    }

    fun clearTypefaceCache() { cachedKey = ""; cachedFace = null }

    /** Copy a picked font file into private storage; true when it loads as a font. */
    fun setFontFile(c: Context, uri: Uri): Boolean {
        val out = File(c.filesDir, CUSTOM_FONT_FILE)
        return try {
            c.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            } ?: return false
            Typeface.createFromFile(out)  // throws on unreadable font data
            clearTypefaceCache()
            true
        } catch (_: Exception) {
            out.delete()
            false
        }
    }
}
