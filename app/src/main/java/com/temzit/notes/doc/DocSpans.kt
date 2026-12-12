package com.temzit.notes.doc

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.Spanned
import android.text.style.CharacterStyle
import android.text.style.LineHeightSpan
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import android.text.style.ParagraphStyle
import android.text.style.ReplacementSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan

/**
 * Span types of the single-surface editor document: the whole note body lives
 * in ONE SpannableStringBuilder so the framework's own selection (native
 * handles, native toolbar) works across the whole note. Pure Kotlin and
 * android.text spans only - no HTML anywhere.
 *
 * The same classes are the converter's markers (DocConverter) and the
 * renderer: paragraph-level styles (heading, quote, list, paragraph
 * bold/italic/strike) are distinct classes from the inline styles so the
 * converter can tell "this whole paragraph is bold" apart from "this range is
 * bold". All sizes/colors come from [DocRender], bound by the surface view.
 */

/** Heading paragraph, level 1..3 (Block.Text.heading). Bigger and bold. */
class HeadingSpan(val level: Int) : MetricAffectingSpan(), ParagraphStyle {
    override fun updateMeasureState(p: TextPaint) {
        p.textSize = DocRender.bodyPx + DocRender.headingDeltaPx(level)
        p.typeface = Typeface.create(DocRender.typeface ?: Typeface.DEFAULT, Typeface.BOLD)
    }
    override fun updateDrawState(p: TextPaint) = updateMeasureState(p)
}

/** Quote paragraph: accent bar on the start side + indent (Block.Text.quote).
 *  The bar follows the paragraph direction (dir from the layout), so RTL
 *  paragraphs get the bar on the right. */
class QuoteSpan : LeadingMarginSpan {
    override fun getLeadingMargin(first: Boolean): Int = DocRender.quoteMarginPx

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int,
        top: Int, baseline: Int, bottom: Int,
        text: CharSequence, lineStart: Int, lineEnd: Int,
        first: Boolean, layout: android.text.Layout
    ) {
        val sp = text as? Spanned
        fun quoteAt(i: Int) = sp != null && i >= 0 && i < text.length &&
            sp.getSpans(i, i + 1, QuoteSpan::class.java).isNotEmpty()
        // a blank line that only ends a quote (it follows quoted text and nothing
        // quoted comes after it) draws no bar: the bar ends under the last text
        if (sp != null && lineStart > 0 && (lineEnd - lineStart <= 1) &&
            (lineEnd <= lineStart || text[lineStart] == '\n') &&
            quoteAt(lineStart - 1) && !quoteAt(lineStart + 1)) return
        val old = p.color
        val oldStyle = p.style
        val bw = DocRender.quoteBarPx
        p.color = DocRender.quoteBarColor
        p.style = Paint.Style.FILL
        val x0 = if (dir >= 0) x.toFloat() else (x - bw).toFloat()
        // Layout passes the VISIBLE line end (without the newline), so ask the layout for the real end
        val realEnd = try { layout.getLineEnd(layout.getLineForOffset(lineStart)) } catch (e: Exception) { lineEnd }
        // one continuous bar: this line continues the bar above / below when the
        // neighbouring line is quoted too (a trailing blank quote line draws nothing)
        val contAbove = lineStart > 0 && quoteAt(lineStart - 1)
        val nextIsTrailingBlank = realEnd < text.length && text[realEnd] == '\n' && !quoteAt(realEnd + 1)
        val contBelow = realEnd < text.length && quoteAt(realEnd) && !nextIsTrailingBlank
        var bar = bottom
        if (!contBelow && realEnd > lineStart && realEnd <= text.length && text[realEnd - 1] == '\n') {
            // last line of the quote: stop right under the text (baseline + descent), not at the
            // line box that also holds the line spacing and the space after the block
            bar = (baseline + p.descent()).toInt().coerceIn(top + 1, bottom)
        }
        c.drawRoundRect(RectF(x0, top.toFloat(), x0 + bw, bar.toFloat()), bw / 2f, bw / 2f, p)
        // squared joins so the rounded ends of neighbouring lines leave no notch
        if (contAbove) c.drawRect(RectF(x0, top.toFloat(), x0 + bw, minOf(top + bw, bar).toFloat()), p)
        if (contBelow) c.drawRect(RectF(x0, maxOf(bar - bw, top).toFloat(), x0 + bw, bar.toFloat()), p)
        p.color = old
        p.style = oldStyle
    }
}

/**
 * One checklist line (one Block.Checklist item): draws the marker (checkbox,
 * bullet or number) on the leading side, first line of the paragraph only.
 * [number] is assigned by the surface's renumber pass for KIND_NUMBER.
 * A done KIND_CHECK line is struck through and faint, like the block editor.
 */
class ListSpan(val kind: Int, var done: Boolean) : LeadingMarginSpan.LeadingMarginSpan2, CharacterStyle() {
    /** 1-based ordinal for KIND_NUMBER, set by SingleSurfaceEditText.renumberLists(). */
    var number: Int = 1

    companion object {
        /** "1." with Western digits. LRM on both sides pins the dot after the
         *  number even when the canvas resolves the run in an RTL paragraph. */
        fun numberLabel(n: Int): String = "\u200E$n.\u200E"
    }

    override fun getLeadingMarginLineCount(): Int = 1
    override fun getLeadingMargin(first: Boolean): Int = if (first)
        (if (kind == com.temzit.notes.Block.Checklist.KIND_CHECK) DocRender.checkMarginPx else DocRender.listMarginPx) else 0

    override fun updateDrawState(p: TextPaint) {
        if (kind == com.temzit.notes.Block.Checklist.KIND_CHECK && done) {
            p.isStrikeThruText = true
            p.color = DocRender.textFaint
        }
    }

    override fun drawLeadingMargin(
        c: Canvas, p: Paint, x: Int, dir: Int,
        top: Int, baseline: Int, bottom: Int,
        text: CharSequence, lineStart: Int, lineEnd: Int,
        first: Boolean, layout: android.text.Layout
    ) {
        if (!first) return
        val oldColor = p.color
        val oldStyle = p.style
        val oldSize = p.textSize
        // marker center: middle of the lowercase text height above the baseline,
        // independent of line spacing and the space after the block
        val cyText = baseline - oldSize * 0.30f
        when (kind) {
            com.temzit.notes.Block.Checklist.KIND_CHECK -> drawCheckbox(c, p, x, dir, cyText)
            com.temzit.notes.Block.Checklist.KIND_BULLET -> {
                p.color = DocRender.markerColor
                p.style = Paint.Style.FILL
                val r = DocRender.bulletRadiusPx
                val cx = x + dir * (DocRender.listMarginPx - DocRender.listGapPx - r)
                c.drawCircle(cx, cyText, r, p)
            }
            else -> { // KIND_NUMBER: digits and dot drawn separately, so no bidi reordering can swap them
                p.color = DocRender.markerColor
                p.style = Paint.Style.FILL
                p.textSize = DocRender.bodyPx
                p.textAlign = Paint.Align.LEFT
                val digits = number.toString()
                val dw = p.measureText(digits)
                val dotW = p.measureText(".")
                if (dir >= 0) {
                    c.drawText(digits, x.toFloat(), baseline.toFloat(), p)
                    c.drawText(".", x + dw, baseline.toFloat(), p)
                } else {
                    // RTL: the number sits at the start edge (right) and the dot follows it
                    // on its left, the way "1." reads in a right-to-left line
                    c.drawText(digits, x - dw, baseline.toFloat(), p)
                    c.drawText(".", x - dw - dotW, baseline.toFloat(), p)
                }
            }
        }
        p.color = oldColor
        p.style = oldStyle
        p.textSize = oldSize
    }

    private fun drawCheckbox(c: Canvas, p: Paint, x: Int, dir: Int, cy: Float) {
        val box = DocRender.checkBoxPx
        // keep the list gap between the box and the line edge (like the
        // bullet): drawn flush at x, the trailing side of the box is eaten by
        // the edge clip on device
        val gap = DocRender.listGapPx
        val x0 = if (dir >= 0) (x + gap).toFloat() else (x - gap - box).toFloat()
        val y0 = cy - box / 2f
        val rect = RectF(x0, y0, x0 + box, y0 + box)
        if (done) {
            p.color = DocRender.accent
            p.style = Paint.Style.FILL
            c.drawRoundRect(rect, box * 0.22f, box * 0.22f, p)
            // white check mark
            p.color = DocRender.checkMarkColor
            p.style = Paint.Style.STROKE
            p.strokeWidth = box * 0.12f
            p.isAntiAlias = true
            val path = Path()
            path.moveTo(x0 + box * 0.22f, y0 + box * 0.52f)
            path.lineTo(x0 + box * 0.44f, y0 + box * 0.74f)
            path.lineTo(x0 + box * 0.80f, y0 + box * 0.28f)
            c.drawPath(path, p)
            p.strokeWidth = 1f
        } else {
            p.color = DocRender.textFaint
            p.style = Paint.Style.STROKE
            p.strokeWidth = box * 0.09f
            c.drawRoundRect(rect, box * 0.22f, box * 0.22f, p)
            p.strokeWidth = 1f
        }
    }
}

/** One span over the whole document: adds the space after each block (the
 *  last line of every \n-terminated paragraph). Items of the same list get a
 *  smaller gap so a list reads as one block. Kept whole-document by the view
 *  (SingleSurfaceEditText.ensureGapSpan). */
class ParaGapSpan : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int,
        fm: Paint.FontMetricsInt
    ) {
        if (end <= start || end > text.length) return
        if (text[end - 1] != '\n') return
        var gap = DocRender.blockGapPx
        if (text is Spanned && end < text.length) {
            val cur = text.getSpans(start, start + 1, ListSpan::class.java).firstOrNull()
            val next = text.getSpans(end, end + 1, ListSpan::class.java).firstOrNull()
            if (cur != null && next != null && cur.kind == next.kind) gap = DocRender.listItemGapPx
        }
        // the framework line-spacing multiplier scales this too, so the visible gap is gap
        val raw = (gap / DocRender.lineSpacingMult).toInt()
        fm.descent += raw
        fm.bottom += raw
    }
}

/** Paragraph-wide bold (Block.Text.bold). Subclasses the framework style so
 *  rendering comes free; the converter matches on the exact class. */
class ParaBoldSpan : StyleSpan(Typeface.BOLD)

/** Paragraph-wide italic (Block.Text.italic). */
class ParaItalicSpan : StyleSpan(Typeface.ITALIC)

/** Paragraph-wide strikethrough (Block.Text.strike). */
class ParaStrikeSpan : StrikethroughSpan()

/** Inline image or drawing (Block.Image) on its own ATTACH placeholder char.
 *  Width follows the block size field (0 = full, 1 = 65%, 2 = 40% of the
 *  content width); height follows the bitmap aspect once decoded. */
class ImageAttachSpan(val path: String, val drawing: Boolean, val size: Int) : ReplacementSpan() {

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        val w = width()
        if (fm != null) {
            val h = (height() / DocRender.lineSpacingMult).toInt()
            fm.ascent = -h
            fm.descent = 0
            fm.top = -h
            fm.bottom = 0
        }
        return w
    }

    fun width(): Int {
        val cw = DocRender.contentWidthPx
        return when (size) {
            1 -> (cw * 0.65f).toInt()
            2 -> (cw * 0.40f).toInt()
            else -> cw
        }.coerceAtLeast(1)
    }

    fun height(): Int {
        val bmp = DocRender.bitmap(path)
        val w = width()
        // the header aspect is known before the bitmap is decoded, so the line
        // height never changes when the bitmap arrives
        val a = DocRender.aspect(path)
        return if (a != null) (w * a).toInt().coerceAtLeast(1)
        else if (bmp != null && bmp.width > 0) (w * bmp.height.toFloat() / bmp.width).toInt()
        else (w * 0.6f).toInt()
    }

    override fun draw(
        canvas: Canvas, text: CharSequence, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) {
        val bmp = DocRender.bitmap(path)
        val w = width().toFloat()
        val h = height().toFloat()
        // own paint: the text paint is shared with the layout, and a translucent
        // color left on it would draw the bitmap almost invisible (grey box)
        val own = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val radius = DocRender.imageRadiusPx.toFloat()
        if (bmp == null) {
            // not decoded yet: neutral box, and ask the surface to load it
            own.style = Paint.Style.FILL
            own.color = DocRender.chipBg
            canvas.drawRoundRect(RectF(x, top.toFloat(), x + w, top + h), radius, radius, own)
            DocRender.onBitmapNeeded?.invoke(path)
            return
        }
        val dst = RectF(x, top.toFloat(), x + w, top + h)
        // his rule: images show with rounded corners
        val clip = Path().apply { addRoundRect(dst, radius, radius, Path.Direction.CW) }
        val save = canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(bmp, null, dst, own)
        canvas.restoreToCount(save)
    }
}

/** Inline audio clip (Block.Audio) on its own ATTACH placeholder char: a
 *  rounded row with a play button and the duration label. */
class AudioAttachSpan(val path: String, val durationMs: Long) : ReplacementSpan() {

    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) {
            val h = (DocRender.audioRowPx / DocRender.lineSpacingMult).toInt()
            fm.ascent = -h
            fm.descent = 0
            fm.top = -h
            fm.bottom = 0
        }
        return DocRender.contentWidthPx.coerceAtLeast(1)
    }

    override fun draw(
        canvas: Canvas, text: CharSequence, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, textPaint: Paint
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG) // never touch the layout's shared paint
        paint.typeface = textPaint.typeface
        val w = DocRender.contentWidthPx.toFloat()
        val h = DocRender.audioRowPx.toFloat()
        val playing = DocRender.playingPath == path
        val pos = if (playing) DocRender.playbackPositionMs().coerceIn(0L, durationMs.coerceAtLeast(1L)) else 0L
        paint.style = Paint.Style.FILL
        paint.color = DocRender.chipBg
        val rect = RectF(x, top.toFloat(), x + w, top + h)
        canvas.drawRoundRect(rect, DocRender.audioRowPx * 0.22f, DocRender.audioRowPx * 0.22f, paint)
        // play / pause button: accent circle + white glyph, on the left of the row
        val r = h * 0.30f
        val cx = x + h * 0.5f
        val cy = top + h / 2f
        paint.color = DocRender.accent
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = DocRender.checkMarkColor
        if (playing) {
            val bw = r * 0.26f
            canvas.drawRect(cx - r * 0.42f, cy - r * 0.45f, cx - r * 0.42f + bw, cy + r * 0.45f, paint)
            canvas.drawRect(cx + r * 0.16f, cy - r * 0.45f, cx + r * 0.16f + bw, cy + r * 0.45f, paint)
        } else {
            val tri = Path()
            tri.moveTo(cx - r * 0.30f, cy - r * 0.45f)
            tri.lineTo(cx - r * 0.30f, cy + r * 0.45f)
            tri.lineTo(cx + r * 0.45f, cy)
            tri.close()
            canvas.drawPath(tri, paint)
        }
        // time label on the far end: "0:03 / 0:12" while playing, total otherwise
        paint.textSize = DocRender.audioLabelPx
        paint.textAlign = Paint.Align.RIGHT
        paint.color = DocRender.textPrimary
        val label = if (playing) "${DocRender.clock(pos)} / ${DocRender.clock(durationMs)}"
        else DocRender.clock(durationMs)
        val pad = h * 0.30f
        val ty = cy - (paint.descent() + paint.ascent()) / 2f
        val lw = paint.measureText("00:00 / 00:00")
        val lx = x + w - pad
        canvas.drawText("\u200E$label\u200E", lx, ty, paint)
        paint.textAlign = Paint.Align.LEFT
        // waveform between the button and the label
        val bx0 = cx + r + h * 0.25f
        val bx1 = lx - lw - h * 0.15f
        if (bx1 - bx0 > h) {
            val peaks = DocRender.peaksFor(path)
            if (peaks == null) DocRender.onPeaksNeeded?.invoke(path)
            val n = peaks?.size ?: 40
            val slot = (bx1 - bx0) / n
            val bar = (slot * 0.55f).coerceAtLeast(2f)
            val maxH = h * 0.62f
            val frac = if (durationMs > 0) pos.toFloat() / durationMs else 0f
            paint.style = Paint.Style.FILL
            for (i in 0 until n) {
                val v = peaks?.get(i) ?: 0.12f
                val bh = (maxH * v).coerceAtLeast(bar)
                val bx = bx0 + slot * i + (slot - bar) / 2f
                paint.color = if (playing && (i + 0.5f) / n <= frac) DocRender.accent else DocRender.textFaint
                canvas.drawRoundRect(RectF(bx, cy - bh / 2f, bx + bar, cy + bh / 2f), bar / 2f, bar / 2f, paint)
            }
        }
    }
}
