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

    /** The typeface for [w], or null for the system default at 400. */
    fun typeface(c: Context, w: Int = weight(c)): Typeface? {
        val base = familyFace(c)
        if (w >= WEIGHT_DEFAULT) return base // 400 as it is; 500/600 via the outline
        // Lighter than the font's own weight: ask for the weight and let the
        // platform pick the Light (300) or Thin/ExtraLight (200) face it ships.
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

    /** Extra stroke (px) that thickens the glyphs for [w]: the light end comes
     *  from the font's own faces, the heavy end from this outline. */
    fun strokePx(c: Context, w: Int = weight(c)): Float {
        val d = c.resources.displayMetrics.density
        return when (w) {
            500 -> 0.45f * d
            600 -> 0.9f * d
            else -> 0f
        }
    }

    /** Extra stroke (px) for the chosen weight. */
    fun weightStrokePx(c: Context): Float = strokePx(c, weight(c))

    // ---------- which weights this font really has ----------

    /** Weights this font actually renders differently from the normal face.
     *  Measured, not asked: the platform answers with the weight it was asked
     *  for even when the font owns no such face, so the only honest test is to
     *  draw the same sample at each weight and compare the ink. 400 is always
     *  there; 500 and 600 always differ because their thickness comes from the
     *  outline; 200 and 300 survive only where the font ships those faces. */
    fun availableWeights(c: Context): List<Int> {
        // keyed by the font itself (not by the chosen weight, which is what we
        // are computing)
        val mtime = if (fontName(c) == FONT_FILE) File(c.filesDir, CUSTOM_FONT_FILE).lastModified() else 0L
        val key = "${fontName(c)}|$mtime|${percent(c)}|${c.resources.displayMetrics.density}"
        cachedWeights[key]?.let { return it }
        val base = inkOf(c, WEIGHT_DEFAULT)
        val out = WEIGHTS.filter { w -> w == WEIGHT_DEFAULT || differs(c, w, base) }
        cachedWeights[key] = out
        return out
    }

    private val cachedWeights = java.util.concurrent.ConcurrentHashMap<String, List<Int>>()

    /** What the detector draws: Arabic note text, because that is what his notes
     *  are made of (a Latin sample would report the Latin faces and promise a
     *  lighter Arabic that the font cannot give). It lives in res/raw, not in
     *  the strings files: it is sample glyphs, not words for the user to read. */
    private fun sample(c: Context): String =
        c.resources.openRawResource(R.raw.weight_sample).bufferedReader().use { it.readText() }.trim()

    private fun differs(c: Context, w: Int, baseInk: Int): Boolean {
        val ink = inkOf(c, w)
        // a real face changes the shape, not just a pixel or two of antialiasing
        return kotlin.math.abs(ink - baseInk) > (baseInk / 50).coerceAtLeast(8)
    }

    /** Dark pixels of the sample drawn at weight [w], the way the app draws a
     *  note: the same typeface and the same stroke, through a real TextView.
     *  Measured through the real text machinery on purpose - a bare Paint
     *  answers differently from a TextView on some fonts, and what matters is
     *  what he will actually see. */
    internal fun inkOf(c: Context, w: Int): Int {
        val tv = TextView(c)
        tv.text = sample(c)
        tv.textSize = 20f
        tv.setTextColor(0xFF000000.toInt())
        tv.typeface = typeface(c, w) ?: Typeface.DEFAULT
        val stroke = strokePx(c, w)
        tv.paint.strokeWidth = stroke
        tv.paint.style = if (stroke > 0f) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
        val spec = android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        tv.measure(spec, spec)
        val bw = tv.measuredWidth.coerceAtLeast(8)
        val bh = tv.measuredHeight.coerceAtLeast(8)
        tv.layout(0, 0, bw, bh)
        val bmp = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        canvas.drawColor(0xFFFFFFFF.toInt())
        tv.draw(canvas)
        var n = 0
        for (y in 0 until bh) for (x in 0 until bw) {
            val px = bmp.getPixel(x, y)
            val lum = (android.graphics.Color.red(px) + android.graphics.Color.green(px) +
                android.graphics.Color.blue(px)) / 3
            if (lum < 235) n++
        }
        bmp.recycle()
        return n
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
