package com.temzit.notes.doc

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.InlineStyles
import com.temzit.notes.StyleRange

/**
 * Two-way converter between the saved block model (Block.Text / Checklist /
 * Image / Audio, the unchanged on-disk format behind Markdown import/export)
 * and the single-surface document: the whole note body as ONE
 * SpannableStringBuilder, so the framework's own selection works across the
 * whole note. Pure Kotlin + android.text spans - no HTML anywhere.
 *
 * Document layout:
 *  - every block is one or more lines; every line ends with '\n', including
 *    the last one (the document terminator), so an empty styled line and an
 *    empty checklist item always own their newline and keep their spans;
 *  - a checklist item is one line carrying a ListSpan;
 *  - an image/audio is one line holding one ATTACH placeholder character
 *    carrying its attachment span;
 *  - text styling is spans: HeadingSpan/QuoteSpan/Para*Span for paragraph
 *    attributes, framework StyleSpan/StrikethroughSpan/UnderlineSpan for
 *    inline StyleRange styles.
 *
 * Canonical form: adjacent text lines with identical paragraph attributes
 * merge into one Block.Text with internal newlines. So toBlocks(toDoc(b))
 * returns b exactly when b is canonical (no adjacent attribute-equal text
 * blocks, spans normalized), and toDoc is a fixpoint: toDoc(toBlocks(d))
 * produces an identical document for any canonical d.
 */
object DocConverter {

    /** Placeholder character carrying an attachment span (image / audio). */
    const val ATTACH = '\uFFFC'

    private const val F = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    // ---------------- blocks -> document ----------------

    fun toDoc(blocks: List<Block>): SpannableStringBuilder {
        val d = SpannableStringBuilder()
        // Spans are collected and applied AFTER all text is appended, so no
        // insertion ever shifts a range. Every line (even an empty one) is
        // followed by its newline, so an empty range legally extends by one.
        val pending = mutableListOf<Triple<Any, Int, Int>>() // span, from, until(exclusive)
        for (b in blocks) {
            when (b) {
                is Block.Text -> {
                    val s = d.length
                    d.append(b.text)
                    val e = d.length
                    // paragraph spans cover the trailing newline: an Enter at
                    // the paragraph end continues the style on the new line
                    val se = e + 1
                    if (b.heading > 0) pending.add(Triple(HeadingSpan(b.heading.coerceIn(1, 3)), s, se))
                    if (b.quote) pending.add(Triple(QuoteSpan(), s, se))
                    if (b.bold) pending.add(Triple(ParaBoldSpan(), s, se))
                    if (b.italic) pending.add(Triple(ParaItalicSpan(), s, se))
                    if (b.strike) pending.add(Triple(ParaStrikeSpan(), s, se))
                    val len = b.text.length
                    for (r in b.spans) {
                        val a = r.start.coerceIn(0, len)
                        val z = r.end.coerceIn(0, len)
                        if (z <= a) continue
                        val span: Any = when (r.kind) {
                            InlineStyles.BOLD -> StyleSpan(Typeface.BOLD)
                            InlineStyles.ITALIC -> StyleSpan(Typeface.ITALIC)
                            InlineStyles.STRIKE -> StrikethroughSpan()
                            InlineStyles.UNDERLINE -> UnderlineSpan()
                            else -> continue
                        }
                        pending.add(Triple(span, s + a, s + z))
                    }
                    d.append('\n')
                }
                is Block.Checklist -> {
                    if (b.items.isEmpty()) {
                        d.append('\n') // degenerate empty list keeps one line
                    } else {
                        for (item in b.items) {
                            val s = d.length
                            d.append(item.text)
                            val e = d.length
                            val se = e + 1 // cover the item's newline (see Text above)
                            pending.add(Triple(ListSpan(b.kind, item.done), s, se))
                            d.append('\n')
                        }
                    }
                }
                is Block.Image -> {
                    val s = d.length
                    d.append(ATTACH)
                    pending.add(Triple(ImageAttachSpan(b.path, b.drawing, b.size), s, s + 1))
                    d.append('\n')
                }
                is Block.Audio -> {
                    val s = d.length
                    d.append(ATTACH)
                    pending.add(Triple(AudioAttachSpan(b.path, b.durationMs), s, s + 1))
                    d.append('\n')
                }
            }
        }
        for ((span, from, until0) in pending) {
            val until = minOf(until0, d.length)
            // paragraph/list spans include text typed at their start (typing into
            // an empty item or heading must stay inside it); attachments and
            // inline styles keep exclusive ends
            val flag = if (span is HeadingSpan || span is QuoteSpan || span is ParaBoldSpan ||
                span is ParaItalicSpan || span is ParaStrikeSpan || span is ListSpan)
                Spanned.SPAN_INCLUSIVE_EXCLUSIVE else F
            if (from < until) d.setSpan(span, from, until, flag)
        }
        return d
    }

    // ---------------- document -> blocks ----------------

    private class TextAcc(
        val start: Int,
        var end: Int,
        val heading: Int,
        val quote: Boolean,
        val bold: Boolean,
        val italic: Boolean,
        val strike: Boolean,
        val sb: StringBuilder = StringBuilder()
    ) {
        fun matches(h: Int, q: Boolean, b: Boolean, i: Boolean, s: Boolean) =
            heading == h && quote == q && bold == b && italic == i && strike == s
    }

    fun toBlocks(doc: Spanned): MutableList<Block> {
        val text = doc.toString()
        val len = text.length
        val out = mutableListOf<Block>()
        if (len == 0) {
            out.add(Block.Text(""))
            return out
        }

        var acc: TextAcc? = null

        fun flushText() {
            val a = acc ?: return
            val t = Block.Text(a.sb.toString(), a.heading, a.bold, a.italic, a.strike)
            t.quote = a.quote
            t.spans = inlineSpans(doc, a.start, a.end, t.text.length)
            InlineStyles.normalize(t.spans, t.text.length)
            out.add(t)
            acc = null
        }

        var lineStart = 0
        while (lineStart < len) {
            var nl = text.indexOf('\n', lineStart)
            if (nl < 0) nl = len
            val lineEnd = nl
            val queryEnd = if (nl < len) nl + 1 else len // include the line's newline

            // attachment placeholders on this line, in position order
            val events = (
                doc.getSpans(lineStart, queryEnd, ImageAttachSpan::class.java).toList() +
                    doc.getSpans(lineStart, queryEnd, AudioAttachSpan::class.java).toList()
                )
                .filter { doc.getSpanStart(it) in lineStart until queryEnd }
                .sortedBy { doc.getSpanStart(it) }

            if (events.isNotEmpty()) {
                flushText()
                var seg = lineStart
                for (span in events) {
                    val p = doc.getSpanStart(span)
                    if (p > seg) out.add(Block.Text(text.substring(seg, p)))
                    when (span) {
                        is ImageAttachSpan -> out.add(Block.Image(span.path, span.drawing, span.size))
                        is AudioAttachSpan -> out.add(Block.Audio(span.path, span.durationMs))
                    }
                    seg = p + 1
                }
                if (lineEnd > seg) out.add(Block.Text(text.substring(seg, lineEnd)))
            } else {
                val listSpan = doc.getSpans(lineStart, queryEnd, ListSpan::class.java).firstOrNull()
                if (listSpan != null) {
                    flushText()
                    val itemText = text.substring(lineStart, lineEnd)
                    val cur = out.lastOrNull() as? Block.Checklist
                    if (cur != null && cur.kind == listSpan.kind) {
                        cur.items.add(CheckItem(itemText, listSpan.done))
                    } else {
                        out.add(Block.Checklist(mutableListOf(CheckItem(itemText, listSpan.done)), listSpan.kind))
                    }
                } else {
                    val heading = doc.getSpans(lineStart, queryEnd, HeadingSpan::class.java)
                        .firstOrNull()?.level ?: 0
                    val quote = doc.getSpans(lineStart, queryEnd, QuoteSpan::class.java).isNotEmpty()
                    val bold = doc.getSpans(lineStart, queryEnd, ParaBoldSpan::class.java).isNotEmpty()
                    val italic = doc.getSpans(lineStart, queryEnd, ParaItalicSpan::class.java).isNotEmpty()
                    val strike = doc.getSpans(lineStart, queryEnd, ParaStrikeSpan::class.java).isNotEmpty()
                    val lineText = text.substring(lineStart, lineEnd)
                    val a = acc
                    if (a != null && a.matches(heading, quote, bold, italic, strike)) {
                        a.sb.append('\n').append(lineText)
                        a.end = lineEnd
                    } else {
                        flushText()
                        acc = TextAcc(lineStart, lineEnd, heading, quote, bold, italic, strike)
                            .also { it.sb.append(lineText) }
                    }
                }
            }

            if (nl >= len) break
            lineStart = nl + 1
            // a trailing newline is the document terminator, not a new line
            if (lineStart == len && text[len - 1] == '\n') break
        }
        flushText()
        if (out.isEmpty()) out.add(Block.Text(""))
        return out
    }

    /** Inline (character) styles overlapping [rs, re) as block-relative
     *  StyleRanges. Paragraph-wide styles are separate classes and skipped. */
    private fun inlineSpans(doc: Spanned, rs: Int, re: Int, blockLen: Int): MutableList<StyleRange> {
        val out = mutableListOf<StyleRange>()
        fun add(kind: String, a: Int, z: Int) {
            val ca = (a - rs).coerceIn(0, blockLen)
            val cz = (z - rs).coerceIn(0, blockLen)
            if (cz > ca) out.add(StyleRange(ca, cz, kind))
        }
        for (sp in doc.getSpans(rs, re, StyleSpan::class.java)) {
            if (sp.javaClass != StyleSpan::class.java) continue // ParaBold/ParaItalic are block-level
            val a = doc.getSpanStart(sp)
            val z = doc.getSpanEnd(sp)
            when (sp.style) {
                Typeface.BOLD -> add(InlineStyles.BOLD, a, z)
                Typeface.ITALIC -> add(InlineStyles.ITALIC, a, z)
                Typeface.BOLD_ITALIC -> { add(InlineStyles.BOLD, a, z); add(InlineStyles.ITALIC, a, z) }
            }
        }
        for (sp in doc.getSpans(rs, re, StrikethroughSpan::class.java)) {
            if (sp.javaClass != StrikethroughSpan::class.java) continue // ParaStrikeSpan is block-level
            add(InlineStyles.STRIKE, doc.getSpanStart(sp), doc.getSpanEnd(sp))
        }
        for (sp in doc.getSpans(rs, re, UnderlineSpan::class.java)) {
            add(InlineStyles.UNDERLINE, doc.getSpanStart(sp), doc.getSpanEnd(sp))
        }
        return out
    }
}
