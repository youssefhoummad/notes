package com.temzit.notes.doc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.content.ContextCompat
import com.temzit.notes.Accent
import com.temzit.notes.Fmt
import com.temzit.notes.FontScale
import com.temzit.notes.MediaFiles
import com.temzit.notes.R
import com.temzit.notes.ThemeColors

/**
 * Render configuration for the single-surface document: every size and color
 * the doc spans draw with, bound from the app's FontScale / Accent /
 * ThemeColors by the surface view (one editor is open at a time, so a shared
 * holder is safe - same pattern as FontScale's typeface cache). Tests can set
 * the fields directly.
 */
object DocRender {
    var bodyPx = 17f * 3f            // overwritten by bind()
    var typeface: Typeface? = null
    /** Extra glyph stroke from the text weight setting (0 = the font's own weight). */
    var weightStrokePx = 0f
    /** Corner radius of an inline image, so photos read as rounded tiles. */
    var imageRadiusPx = 24
    var textPrimary = 0xFF000000.toInt()
    var textFaint = 0x66000000
    var accent = 0xFF000000.toInt()
    var quoteBarColor = 0xFF000000.toInt()
    var markerColor = 0xFF000000.toInt()
    var chipBg = 0x11000000
    var checkMarkColor = 0xFFFFFFFF.toInt()

    var quoteBarPx = 12
    var quoteMarginPx = 56
    var listMarginPx = 72
    var checkMarginPx = 110
    var listGapPx = 24
    var bulletRadiusPx = 9f
    var checkBoxPx = 52
    var audioRowPx = 174
    var audioLabelPx = 40f
    /** Space after each block (paragraph, heading, quote, list, attachment). */
    /** Line height multiplier for text lines (the block editor used 1.55). */
    const val lineSpacingMult = 1.55f
    var blockGapPx = 30
    /** Smaller space between two items of the same list. */
    var listItemGapPx = 9

    /** Audio playback state, written by the host: the clip being played (or
     *  null) and a provider of its current position in ms. */
    @Volatile var playingPath: String? = null
    @Volatile var playbackPositionMs: () -> Long = { 0L }
    /** Called from a draw pass when a clip has no waveform yet. */
    @Volatile var onPeaksNeeded: ((String) -> Unit)? = null
    private val peaks = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()
    fun peaksFor(path: String): FloatArray? = peaks[path]
    fun putPeaks(path: String, p: FloatArray) { peaks[path] = p }
    @Volatile var appContext: Context? = null

    /** m:ss with Western digits regardless of the UI locale. */
    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0L)) / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    private val aspects = java.util.concurrent.ConcurrentHashMap<String, Float>()
    /** Height/width of the stored image, read from its header (cheap) so the
     *  text layout has the right line height before the bitmap is decoded. */
    fun aspect(path: String): Float? {
        aspects[path]?.let { return it }
        val c = appContext ?: return null
        return try {
            val f = MediaFiles.file(c, path)
            if (!f.exists()) return null
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            var w = o.outWidth; var h = o.outHeight
            try {
                val deg = androidx.exifinterface.media.ExifInterface(f.absolutePath)
                    .getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)
                if (deg == 6 || deg == 8) { val t = w; w = h; h = t }
            } catch (_: Exception) {}
            val a = h.toFloat() / w
            aspects[path] = a
            a
        } catch (_: Throwable) { null }
    }

    /** Usable width for attachments (view width minus padding); set by the view. */
    @Volatile var contentWidthPx = 0

    /** "Audio clip · 1:23" label builder, bound from resources by the view. */
    var audioLabel: (Long) -> String = { ms -> Fmt.duration(ms) }

    /** Called on a cache miss from a draw pass; the view decodes async. */
    @Volatile var onBitmapNeeded: ((String) -> Unit)? = null

    private val bitmaps = LruCache<String, Bitmap>(24)

    fun bitmap(path: String): Bitmap? = bitmaps.get(path)
    fun putBitmap(path: String, bmp: Bitmap) { bitmaps.put(path, bmp) }
    fun clearBitmaps() { bitmaps.evictAll() }

    fun headingDeltaPx(level: Int): Float = when (level) {
        1 -> h1DeltaPx; 2 -> h2DeltaPx; else -> h3DeltaPx
    }
    private var h1DeltaPx = 21f
    private var h2DeltaPx = 15f
    private var h3DeltaPx = 10.5f

    /** Compute everything from the user's settings and this note's theme. */
    fun bind(c: Context, theme: Int) {
        appContext = c.applicationContext
        val sd = c.resources.displayMetrics.scaledDensity
        val d = c.resources.displayMetrics.density
        bodyPx = FontScale.body(c) * sd
        typeface = FontScale.typeface(c)
        weightStrokePx = FontScale.weightStrokePx(c)
        imageRadiusPx = (12 * d).toInt().coerceAtLeast(4)
        h1DeltaPx = FontScale.headingDelta(1) * sd
        h2DeltaPx = FontScale.headingDelta(2) * sd
        h3DeltaPx = FontScale.headingDelta(3) * sd
        textPrimary = ThemeColors.textPrimary(c, theme)
        textFaint = ThemeColors.textFaint(c, theme)
        accent = Accent.current(c)
        quoteBarColor = accent
        markerColor = textPrimary
        chipBg = ContextCompat.getColor(c, R.color.chip_bg)
        checkMarkColor = 0xFFFFFFFF.toInt()
        quoteBarPx = (3 * d).toInt().coerceAtLeast(2)
        quoteMarginPx = (14 * d).toInt() + quoteBarPx + (8 * d).toInt()
        listMarginPx = (28 * d).toInt()
        listGapPx = (10 * d).toInt()
        bulletRadiusPx = 2.6f * d
        checkBoxPx = (20 * d).toInt()
        // checkbox lines need a wider margin: edge inset + box + text gap,
        // so the box sits between the line edge and the text with air on both
        // sides (a 28dp margin forces the box into the text)
        checkMarginPx = listGapPx + checkBoxPx + listGapPx
        audioRowPx = (58 * d).toInt()
        blockGapPx = (10 * d).toInt()
        listItemGapPx = (3 * d).toInt()
        audioLabelPx = 13.5f * sd
        audioLabel = { ms -> "${c.getString(R.string.audio_clip)} · ${Fmt.duration(ms)}" }
    }

    /** Async decode entry used by the surface view; runs the loader off the
     *  UI thread elsewhere and stores the result here. */
    fun decodeBlocking(c: Context, path: String): Bitmap? =
        MediaFiles.thumb(c, path, contentWidthPx.takeIf { it > 0 } ?: 1080)
}
