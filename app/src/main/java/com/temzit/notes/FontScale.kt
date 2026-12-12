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

    /** Font weight choices (his request: 200..600). 400 = normal. */
    const val WEIGHT_DEFAULT = 400
    val WEIGHTS = intArrayOf(200, 300, 400, 500, 600)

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

    /** The chosen typeface, or null for the system default. The weight is NOT
     *  requested from the platform: for fonts that do not own a face at that
     *  weight (Arabic system fonts, a single-weight custom file) the platform
     *  answers with the nearest face but still reports the requested weight, so
     *  the three steps would silently collapse into one. The outline in
     *  [weightStrokePx] carries them instead, on every font. */
    fun typeface(c: Context): Typeface? {
        val base = familyFace(c)
        val w = weight(c)
        if (w >= WEIGHT_DEFAULT) return base // 400 as it is; 500/600 via the outline
        // Lighter than the font's own weight: ask for the weight and let the
        // platform pick the Light (300) or Thin/ExtraLight (200) face it ships.
        // A font with no lighter face answers with the regular one, so those
        // steps then look like 400 - Android cannot thin a glyph.
        if (fontName(c) == FONT_FILE) {
            // a picked font file: only a variable font can answer with another
            // weight, through its own variation axis
            val f = File(c.filesDir, CUSTOM_FONT_FILE)
            if (!f.exists()) return base
            val key = "${f.lastModified()}_${f.length()}_$w"
            if (varKey == key) return varFace ?: base
            val made = try {
                Typeface.Builder(f).setFontVariationSettings("'wght' $w").build()
            } catch (_: Exception) { null }
            varFace = made
            varKey = key
            return made ?: base
        }
        if (Build.VERSION.SDK_INT < 28) return base
        return Typeface.create(base ?: Typeface.DEFAULT, w, false)
    }

    @Volatile private var varFace: Typeface? = null
    @Volatile private var varKey: String = ""

    /** Extra stroke (px) that thickens the glyphs for the chosen weight:
     *  300 and 400 = the font as it is (300 is the font's own Light face, when
     *  it has one), 500 and 600 step up from there. */
    fun weightStrokePx(c: Context): Float {
        val d = c.resources.displayMetrics.density
        return when (weight(c)) {
            500 -> 0.45f * d
            600 -> 0.9f * d
            else -> 0f
        }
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
