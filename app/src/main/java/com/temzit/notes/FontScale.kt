package com.temzit.notes

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.widget.TextView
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

    /** Text weight choices (his request: 400, 500, 600). 400 = normal. */
    const val WEIGHT_DEFAULT = 400
    val WEIGHTS = intArrayOf(400, 500, 600)

    /** Chosen text weight: 400 (normal), 500 (medium) or 600 (semibold). */
    fun weight(c: Context): Int {
        val v = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getInt("fontweight", WEIGHT_DEFAULT)
        return if (v in WEIGHTS) v else WEIGHT_DEFAULT
    }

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
        return "${percent(c)}|$f|$mtime|${weight(c)}"
    }

    private fun scaled(c: Context, base: Float): Float = base * percent(c) / 100f

    fun body(c: Context): Float = scaled(c, 17f)
    fun cardTitle(c: Context): Float = scaled(c, 18.5f)
    fun cardPreview(c: Context): Float = scaled(c, 15.5f)
    fun headingDelta(level: Int): Float = when (level) { 1 -> 7f; 2 -> 5f; 3 -> 3.5f; else -> 0f }

    @Volatile private var cachedFace: Typeface? = null
    @Volatile private var cachedKey: String = ""

    /** The chosen font family at its normal weight, or null for the system default. */
    private fun familyFace(c: Context): Typeface? {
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

    /** The chosen typeface carrying the chosen weight, or null for the system default at 400. */
    fun typeface(c: Context): Typeface? {
        val w = weight(c)
        val base = familyFace(c)
        if (w == WEIGHT_DEFAULT) return base
        // weight-aware faces exist from Android 9; older systems get the extra
        // stroke only, which is applied by weightStrokePx
        if (Build.VERSION.SDK_INT < 28) return base
        return Typeface.create(base ?: Typeface.DEFAULT, w, false)
    }

    /** The heaviest face the chosen font really has for [w]: a font that only
     *  ships one or two weights answers with the nearest it owns. */
    private fun availableWeight(c: Context, w: Int): Int {
        if (Build.VERSION.SDK_INT < 28) return WEIGHT_DEFAULT
        val name = when (fontName(c)) {
            FONT_SERIF -> "serif"
            FONT_MONO -> "monospace"
            FONT_FILE -> null
            else -> "sans-serif"
        }
        val tf = if (name != null) Typeface.create(name, w, false) else (familyFace(c) ?: return w)
        return tf.weight
    }

    /** Extra stroke (px) added to the glyphs when the font has no face as heavy
     *  as the chosen weight, so 500 and 600 still read heavier than 400 on a
     *  font that ships a single weight (one 100 step ~ 0.35dp). */
    fun weightStrokePx(c: Context): Float {
        val w = weight(c)
        if (w == WEIGHT_DEFAULT) return 0f
        val gap = (w - availableWeight(c, w)).coerceAtLeast(0)
        if (gap == 0) return 0f
        return gap / 100f * 0.35f * c.resources.displayMetrics.density
    }

    /** Apply the chosen weight's extra stroke to a view that draws note text. */
    fun applyWeight(tv: TextView) {
        val stroke = weightStrokePx(tv.context)
        tv.paint.strokeWidth = stroke
        tv.paint.style = if (stroke > 0f) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
        tv.invalidate()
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
