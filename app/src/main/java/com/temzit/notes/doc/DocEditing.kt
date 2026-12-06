package com.temzit.notes.doc

import android.graphics.Typeface
import android.text.Editable
import android.text.SpannableStringBuilder
import com.temzit.notes.BlockOps
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.temzit.notes.Block
import com.temzit.notes.InlineStyles

/**
 * Editing operations on the single-surface document, ported from the block
 * editor's ListEditing / BlockOps rules so behavior matches exactly. Pure
 * functions over the Editable: the view only intercepts keys and calls these.
 *
 * Line convention: a line is [lineStart, lineEnd) text plus its newline at
 * lineEnd (when present); spans of an empty line cover that newline, so span
 * math always works on [lineStart, lineEnd + 1).
 */
object DocEditing {

    private const val F = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    /** paragraph/list spans: text typed at their start belongs to them */
    private const val FP = Spanned.SPAN_INCLUSIVE_EXCLUSIVE

    fun lineStart(s: CharSequence, pos: Int): Int = ListEditingLineStart(s, pos)

    private fun ListEditingLineStart(s: CharSequence, pos: Int): Int {
        var i = pos.coerceIn(0, s.length)
        while (i > 0 && s[i - 1] != '\n') i--
        return i
    }

    /** End of the line containing [pos], excluding its newline. */
    fun lineEnd(s: CharSequence, pos: Int): Int {
        val nl = s.indexOf('\n', pos.coerceIn(0, s.length))
        return if (nl < 0) s.length else nl
    }

    /** Span range covering line [ls, le]: includes the newline when present. */
    private fun spanEnd(s: CharSequence, le: Int): Int = if (le < s.length) le + 1 else le

    // ---------- paragraph attribute spans ----------

    /** Remove spans of class [clazz] intersecting [s, e), splitting any that
     *  extend past the range. */
    fun <T : Any> removeSpans(doc: Editable, clazz: Class<T>, s: Int, e: Int) {
        for (sp in doc.getSpans(s, e, clazz)) {
            val a = doc.getSpanStart(sp)
            val z = doc.getSpanEnd(sp)
            doc.removeSpan(sp)
            if (a < s) doc.setSpan(sp, a, s, doc.getSpanFlags(sp))
            if (z > e) {
                val copy = when (sp) {
                    is HeadingSpan -> HeadingSpan(sp.level)
                    is ListSpan -> ListSpan(sp.kind, sp.done)
                    is QuoteSpan -> QuoteSpan()
                    is ParaBoldSpan -> ParaBoldSpan()
                    is ParaItalicSpan -> ParaItalicSpan()
                    is ParaStrikeSpan -> ParaStrikeSpan()
                    else -> null
                }
                if (copy != null) doc.setSpan(copy, e, z, doc.getSpanFlags(sp)) else if (a < s) { /* re-used above */ }
            }
        }
    }

    private fun headingOf(doc: Editable, ls: Int, le: Int): Int =
        doc.getSpans(ls, spanEnd(doc, le), HeadingSpan::class.java).firstOrNull()?.level ?: 0

    private fun hasPara(doc: Editable, ls: Int, le: Int, c: Class<out Any>) =
        doc.getSpans(ls, spanEnd(doc, le), c).isNotEmpty()

    /** True when the line has any paragraph style (heading, quote, para b/i/s). */
    fun lineIsStyled(doc: Editable, ls: Int, le: Int): Boolean =
        headingOf(doc, ls, le) > 0 || hasPara(doc, ls, le, QuoteSpan::class.java) ||
            hasPara(doc, ls, le, ParaBoldSpan::class.java) ||
            hasPara(doc, ls, le, ParaItalicSpan::class.java) ||
            hasPara(doc, ls, le, ParaStrikeSpan::class.java)

    /** Apply [span] over each line in [s, e) (one span over the whole range:
     *  paragraph spans apply per line by intersection). */
    private fun addPara(doc: Editable, span: Any, s: Int, e: Int) {
        doc.setSpan(span, s, maxOf(e, s + 1).coerceAtMost(doc.length), if (span is ListSpan || span is HeadingSpan || span is QuoteSpan || span is ParaBoldSpan || span is ParaItalicSpan || span is ParaStrikeSpan) FP else F)
    }

    /** Heading on the line(s) covering [s, e); level 0 clears. */
    fun setHeading(doc: Editable, s: Int, e: Int, level: Int) {
        val ls = lineStart(doc, s)
        val le = spanEnd(doc, lineEnd(doc, e))
        removeSpans(doc, HeadingSpan::class.java, ls, le)
        if (level > 0) addPara(doc, HeadingSpan(level), ls, le)
    }

    fun toggleQuote(doc: Editable, s: Int, e: Int) {
        val ls = lineStart(doc, s)
        val le = spanEnd(doc, lineEnd(doc, e))
        if (hasPara(doc, ls, lineEnd(doc, e), QuoteSpan::class.java)) removeSpans(doc, QuoteSpan::class.java, ls, le)
        else addPara(doc, QuoteSpan(), ls, le)
    }

    /** Paragraph-wide bold/italic/strike toggle on the line(s) in [s, e). */
    fun toggleParaStyle(doc: Editable, s: Int, e: Int, kind: String) {
        val ls = lineStart(doc, s)
        val le = spanEnd(doc, lineEnd(doc, e))
        val (clazz, make) = when (kind) {
            InlineStyles.BOLD -> ParaBoldSpan::class.java to { ParaBoldSpan() }
            InlineStyles.ITALIC -> ParaItalicSpan::class.java to { ParaItalicSpan() }
            else -> ParaStrikeSpan::class.java to { ParaStrikeSpan() }
        }
        if (hasPara(doc, ls, lineEnd(doc, e), clazz)) removeSpans(doc, clazz, ls, le)
        else addPara(doc, make(), ls, le)
    }

    /** عادي: strip every paragraph and inline style from the line(s) in [s, e). */
    fun clearParagraph(doc: Editable, s: Int, e: Int) {
        val ls = lineStart(doc, s)
        val le = spanEnd(doc, lineEnd(doc, e))
        removeSpans(doc, HeadingSpan::class.java, ls, le)
        removeSpans(doc, QuoteSpan::class.java, ls, le)
        removeSpans(doc, ParaBoldSpan::class.java, ls, le)
        removeSpans(doc, ParaItalicSpan::class.java, ls, le)
        removeSpans(doc, ParaStrikeSpan::class.java, ls, le)
        removeSpans(doc, StyleSpan::class.java, ls, le)
        removeSpans(doc, StrikethroughSpan::class.java, ls, le)
        removeSpans(doc, UnderlineSpan::class.java, ls, le)
    }

    // ---------- inline (character) styles ----------

    private fun inlineClass(kind: String): Class<out Any> = when (kind) {
        InlineStyles.BOLD, InlineStyles.ITALIC -> StyleSpan::class.java
        InlineStyles.STRIKE -> StrikethroughSpan::class.java
        else -> UnderlineSpan::class.java
    }

    private fun inlineMatch(sp: Any, kind: String): Boolean = when (kind) {
        InlineStyles.BOLD -> sp is StyleSpan && sp.javaClass == StyleSpan::class.java &&
            (sp.style == Typeface.BOLD || sp.style == Typeface.BOLD_ITALIC)
        InlineStyles.ITALIC -> sp is StyleSpan && sp.javaClass == StyleSpan::class.java &&
            (sp.style == Typeface.ITALIC || sp.style == Typeface.BOLD_ITALIC)
        InlineStyles.STRIKE -> sp is StrikethroughSpan && sp.javaClass == StrikethroughSpan::class.java
        else -> sp is UnderlineSpan
    }

    private fun newInline(kind: String): Any = when (kind) {
        InlineStyles.BOLD -> StyleSpan(Typeface.BOLD)
        InlineStyles.ITALIC -> StyleSpan(Typeface.ITALIC)
        InlineStyles.STRIKE -> StrikethroughSpan()
        else -> UnderlineSpan()
    }

    /** Every position in [s, e) covered by inline [k]? */
    fun inlineCovered(doc: Editable, s: Int, e: Int, k: String): Boolean {
        if (e <= s) return false
        var cur = s
        val spans = doc.getSpans(s, e, inlineClass(k))
            .filter { inlineMatch(it, k) }
            .map { doc.getSpanStart(it) to doc.getSpanEnd(it) }
            .sortedBy { it.first }
        for ((a, z) in spans) {
            if (a > cur) break
            if (z > cur) cur = z
            if (cur >= e) return true
        }
        return cur >= e
    }

    /** Toggle inline [kind] over [s, e) (adds one span, or removes with splits). */
    fun toggleInline(doc: Editable, s: Int, e: Int, kind: String) {
        if (e <= s) return
        if (inlineCovered(doc, s, e, k = kind)) {
            // remove only matching spans
            for (sp in doc.getSpans(s, e, inlineClass(kind))) {
                if (!inlineMatch(sp, kind)) continue
                val a = doc.getSpanStart(sp)
                val z = doc.getSpanEnd(sp)
                doc.removeSpan(sp)
                if (a < s) doc.setSpan(sp, a, s, F)
                if (z > e) doc.setSpan(newInline(kind), e, z, F)
            }
        } else {
            doc.setSpan(newInline(kind), s, e, F)
        }
    }

    // ---------- lists ----------

    /** ListSpan of the line, if any. */
    fun listSpanAt(doc: Editable, ls: Int, le: Int): ListSpan? =
        doc.getSpans(ls, spanEnd(doc, le), ListSpan::class.java).firstOrNull()

    /** Turn the line(s) in [s, e) into list items of [kind] (clears paragraph
     *  styles on them). Same kind toggles back to plain text; a different kind
     *  retypes. Returns the resulting kind, or null when toggled off. */
    fun setList(doc: Editable, s: Int, e: Int, kind: Int): Int? {
        var ls = lineStart(doc, s)
        val end = lineEnd(doc, e)
        val existing = mutableListOf<Pair<ListSpan, Int>>() // span to line start
        while (ls <= end) {
            val le = lineEnd(doc, ls)
            listSpanAt(doc, ls, le)?.let { existing.add(it to ls) }
            if (le >= doc.length) break
            ls = le + 1
        }
        val allSame = existing.isNotEmpty() && existing.all { it.first.kind == kind }
        val oldDone = existing.associate { it.second to it.first.done }
        ls = lineStart(doc, s)
        while (ls <= end) {
            val le = lineEnd(doc, ls)
            val se = spanEnd(doc, le)
            if (allSame) {
                removeSpans(doc, ListSpan::class.java, ls, se)
            } else {
                removeSpans(doc, ListSpan::class.java, ls, se)
                removeSpans(doc, HeadingSpan::class.java, ls, se)
                removeSpans(doc, QuoteSpan::class.java, ls, se)
                removeSpans(doc, ParaBoldSpan::class.java, ls, se)
                removeSpans(doc, ParaItalicSpan::class.java, ls, se)
                removeSpans(doc, ParaStrikeSpan::class.java, ls, se)
                val wasDone = oldDone[ls] ?: false
                doc.setSpan(ListSpan(kind, wasDone && kind == Block.Checklist.KIND_CHECK), ls, maxOf(se, ls + 1).coerceAtMost(doc.length), FP)
            }
            if (le >= doc.length) break
            ls = le + 1
        }
        return if (allSame) null else kind
    }

    // ---------- Enter / Backspace ----------

    data class EditOutcome(val cursor: Int, val exitedEmptyItem: Boolean = false)

    /**
     * A newline was just inserted at [p] (the IME path reports it from the
     * watcher; every path ends here, one rule).
     *  - list item with text, caret inside/at end: the item splits; the new
     *    line is a fresh item.
     *  - caret at the very start of an item with text: an empty item opens
     *    above (matches enterOnItem splitting at caret 0).
     *  - empty list item: the item exits the list (one plain empty line).
     *  - Enter at the very end of a heading line: the new line is plain (v50).
     *  - Enter on an empty styled line: exit the style; empty exit lines die.
     *  - anything else: a plain newline.
     */
    fun onNewlineInserted(doc: Editable, p: Int): EditOutcome {
        val ls = lineStart(doc, p)
        // span-exclusive insertion can shift the line's span onto the NEW
        // line, so check both the old line [ls, p) and the new one [p+1, ..)
        val spanOld = listSpanAt(doc, ls, p)
        val spanNew = listSpanAt(doc, p + 1, lineEnd(doc, p + 1))
        when {
            spanOld != null && p == ls -> {
                // the newline went in at the very start of the item line
                // (the span grew over it): empty item above, or exit when the
                // rest of the line is empty too
                val rest = lineEnd(doc, p + 1) == p + 1
                val kind = spanOld.kind
                if (rest) {
                    removeSpans(doc, ListSpan::class.java, ls, spanEnd(doc, lineEnd(doc, p + 1)))
                    doc.delete(p, p + 1)
                    return EditOutcome(ls, exitedEmptyItem = true)
                }
                doc.removeSpan(spanOld)
                doc.setSpan(spanOld, ls, ls + 1, FP)
                doc.setSpan(ListSpan(kind, false), ls + 1, spanEnd(doc, lineEnd(doc, ls + 1)), FP)
                return EditOutcome(p + 1)
            }
            spanOld != null -> {
                // caret inside the item text or at its end: split the item
                val spA = doc.getSpanStart(spanOld)
                doc.removeSpan(spanOld)
                doc.setSpan(spanOld, spA, p, FP)
                doc.setSpan(ListSpan(spanOld.kind, false), p + 1, spanEnd(doc, lineEnd(doc, p + 1)), FP)
                return EditOutcome(p + 1)
            }
            spanNew != null -> {
                // the newline went in at the very start of the item line
                val newEmpty = lineEnd(doc, p + 1) == p + 1
                if (newEmpty) {
                    // Enter on an EMPTY item: exit the list; the two empty
                    // lines collapse into one plain empty line
                    removeSpans(doc, ListSpan::class.java, p + 1, spanEnd(doc, lineEnd(doc, p + 1)))
                    doc.delete(p, p + 1)
                    return EditOutcome(ls, exitedEmptyItem = true)
                }
                // caret at the start of an item with text: empty item above
                doc.setSpan(ListSpan(spanNew.kind, false), ls, spanEnd(doc, ls), FP)
                return EditOutcome(p + 1)
            }
        }
        val heading = headingOf(doc, ls, p)
        val styled = lineIsStyled(doc, ls, p)
        if (styled) {
            if (p == ls) {
                // Enter on an EMPTY styled line: exit the style (BlockOps) -
                // text before stays styled, what follows becomes plain, and
                // the empty exit lines are removed.
                val paraEnd = paraStyleEnd(doc, ls, p)
                var beforeEnd = if (p > 0) p - 1 else 0
                while (beforeEnd > 0 && doc[beforeEnd - 1] == '\n') beforeEnd--
                var afterStart = (p + 1).coerceAtMost(doc.length)
                while (afterStart < paraEnd && afterStart < doc.length && doc[afterStart] == '\n') afterStart++
                val afterLen = paraEnd - afterStart
                val hasAfter = afterStart < doc.length
                doc.delete(beforeEnd, afterStart)
                // the exit newlines collapse to exactly one block separator
                if (beforeEnd > 0 && beforeEnd < doc.length) doc.insert(beforeEnd, "\n")
                // the after-text (now at [beforeEnd + 1, +1 + afterLen)) is plain
                val shift = if (beforeEnd > 0 && beforeEnd < doc.length) 1 else 0
                for (c in listOf(HeadingSpan::class.java, QuoteSpan::class.java, ParaBoldSpan::class.java,
                    ParaItalicSpan::class.java, ParaStrikeSpan::class.java)) {
                    removeSpans(doc, c, beforeEnd + shift, beforeEnd + shift + afterLen)
                }
                // cursor to the plain paragraph (its start when text follows)
                return EditOutcome(if (hasAfter) beforeEnd + shift else beforeEnd)
            }
            // Enter at the very END of the heading text: the heading keeps
            // its text and the new line below is a NORMAL paragraph (his v50
            // rule). Only newlines may follow the caret inside the heading.
            if (heading > 0 && p > ls) {
                val hz = doc.getSpans(ls, p + 1, HeadingSpan::class.java)
                    .maxOfOrNull { doc.getSpanEnd(it) } ?: 0
                if (hz > p && (p + 1 until hz).all { doc[it] == '\n' }) {
                    removeSpans(doc, HeadingSpan::class.java, p + 1, hz)
                    return EditOutcome(p + 1)
                }
            }
        }
        return EditOutcome(p + 1)
    }

    /** End of the styled run starting on this line (furthest paragraph-span end). */
    private fun paraStyleEnd(doc: Editable, ls: Int, le: Int): Int {
        var end = le
        for (c in listOf(HeadingSpan::class.java, QuoteSpan::class.java, ParaBoldSpan::class.java,
            ParaItalicSpan::class.java, ParaStrikeSpan::class.java)) {
            for (sp in doc.getSpans(ls, spanEnd(doc, le), c)) end = maxOf(end, doc.getSpanEnd(sp))
        }
        return end
    }

    /**
     * Backspace with the cursor at [pos] which is the start of its line.
     * Returns the new cursor offset, or -1 to let the framework handle it.
     *  - empty list item: the line is deleted.
     *  - first list item with text: it becomes a plain text line.
     *  - later list item with text: merges into the previous item.
     *  - styled text line: styles clear first (text kept).
     *  - empty plain line after an attachment: the line is deleted.
     */
    fun onBackspaceAtLineStart(doc: Editable, pos: Int): Int {
        if (pos < 0) return -1
        val ls = lineStart(doc, pos)
        if (pos != ls) return -1
        val le = lineEnd(doc, pos)
        val list = listSpanAt(doc, ls, le)
        if (list != null) {
            if (ls == 0) {
                // first line of the note: it just stops being a list item
                removeSpans(doc, ListSpan::class.java, 0, spanEnd(doc, le))
                return 0
            }
            val prevLs = lineStart(doc, ls - 1)
            val prevLe = lineEnd(doc, ls - 1)
            val prevList = listSpanAt(doc, prevLs, prevLe)
            if (le == ls) {
                // empty item: delete the whole line; drop its span first so
                // no zero-length leftover sticks to the next line. The caret
                // lands at the END of the previous row, so a further delete
                // eats that row's text instead of removing another row
                removeSpans(doc, ListSpan::class.java, ls, spanEnd(doc, le))
                doc.delete(ls, spanEnd(doc, le))
                return (ls - 1).coerceAtLeast(0)
            }
            if (prevList != null && prevList.kind == list.kind) {
                // merge into the previous item: drop this line's span, join lines
                removeSpans(doc, ListSpan::class.java, ls, spanEnd(doc, le))
                doc.delete(ls - 1, ls)
                return ls - 1
            }
            // first item with text: becomes a plain text line
            removeSpans(doc, ListSpan::class.java, ls, spanEnd(doc, le))
            return ls
        }
        if (lineIsStyled(doc, ls, le)) {
            clearParagraph(doc, ls, le)
            return ls
        }
        // empty plain line right after an attachment line: delete the line
        if (le == ls && ls > 0) {
            val pls = lineStart(doc, ls - 1)
            val ple = lineEnd(doc, ls - 1)
            val hasAttach = doc.getSpans(pls, spanEnd(doc, ple), ImageAttachSpan::class.java).isNotEmpty() ||
                doc.getSpans(pls, spanEnd(doc, ple), AudioAttachSpan::class.java).isNotEmpty()
            if (hasAttach) {
                doc.delete(ls - 1, spanEnd(doc, le))
                return (ls - 1).coerceAtLeast(0)
            }
        }
        return -1
    }

    /** The document always ends with the terminator newline. */
    fun ensureTerminator(doc: Editable) {
        if (doc.isEmpty() || doc[doc.length - 1] != '\n') doc.append('\n')
    }

    /** "1. " / "- " typed at the start of a line: convert the line to a list
     *  item of that kind. [sp] is the index of the just-typed space. Returns
     *  the list kind applied, or null. */
    fun applyListPrefix(doc: Editable, sp: Int): Int? {
        val kind = com.temzit.notes.ListEditing.listPrefixKind(doc, sp) ?: return null
        val ls = lineStart(doc, sp)
        doc.delete(ls, sp + 1)
        setList(doc, ls, ls, kind)
        return kind
    }

    // ---------- toolbar host helpers ----------

    /** The line range [start, end] of the contiguous same-kind list run that
     *  contains the line at [pos], or null when that line is not a list item.
     *  The block editor retyped/toggled the WHOLE list, so toolbar actions on
     *  a list line expand to this run. */
    fun listRun(doc: Editable, pos: Int): Pair<Int, Int>? {
        val ls0 = lineStart(doc, pos)
        val sp0 = listSpanAt(doc, ls0, lineEnd(doc, ls0)) ?: return null
        var first = ls0
        while (first > 0) {
            val pls = lineStart(doc, first - 1)
            val sp = listSpanAt(doc, pls, lineEnd(doc, pls))
            if (sp == null || sp.kind != sp0.kind) break
            first = pls
        }
        var last = ls0
        while (true) {
            val le = lineEnd(doc, last)
            if (le >= doc.length) break
            val nls = le + 1
            if (nls >= doc.length) break
            val sp = listSpanAt(doc, nls, lineEnd(doc, nls))
            if (sp == null || sp.kind != sp0.kind) break
            last = nls
        }
        return first to last
    }

    /** Toolbar list action: from a list line the whole run is retyped (or
     *  turned back to plain text when it already has [kind]); otherwise the
     *  selected lines become items. Returns the resulting kind or null. */
    fun toolbarList(doc: Editable, s: Int, e: Int, kind: Int): Int? {
        val run = if (s == e) listRun(doc, s) else null
        return if (run != null) setList(doc, run.first, run.second, kind) else setList(doc, s, e, kind)
    }

    /**
     * Move the checklist line starting at [ls] inside its same-kind run so
     * unchecked items stay above checked ones: a line whose ListSpan is now
     * done sinks to the bottom of the run; a line just unchecked rises back
     * to just above the first done item. Task notes use this on every
     * checkbox tap (his rule: completed items go down). The whole run is
     * rebuilt with fresh spans: delete/insert of a spanned slice merges and
     * drops list spans. No-op for non-check kinds and single-line runs.
     * Returns the moved line's new start.
     */
    fun sinkCheckedLine(doc: Editable, ls: Int): Int {
        val sp = listSpanAt(doc, ls, lineEnd(doc, ls)) ?: return ls
        if (sp.kind != com.temzit.notes.Block.Checklist.KIND_CHECK) return ls
        val run = listRun(doc, ls) ?: return ls
        if (run.first == run.second) return ls
        // the run's items in order, and which one is being moved
        val items = mutableListOf<Pair<String, Boolean>>()
        var movedIndex = -1
        var cur = run.first
        while (cur <= run.second) {
            val le = lineEnd(doc, cur)
            val isp = listSpanAt(doc, cur, le) ?: break
            if (cur == ls) movedIndex = items.size
            items.add(doc.subSequence(cur, le).toString() to isp.done)
            val next = spanEnd(doc, le)
            if (next <= cur) break
            cur = next
        }
        if (movedIndex < 0) return ls
        val moved = items.removeAt(movedIndex)
        val insertAt = if (moved.second) items.size
            else items.indexOfFirst { it.second }.let { if (it < 0) items.size else it }
        items.add(insertAt, moved)
        // rebuild the run region with one fresh ListSpan per line
        val regionStart = run.first
        val regionEnd = spanEnd(doc, lineEnd(doc, run.second))
        removeSpans(doc, ListSpan::class.java, regionStart, regionEnd)
        val sb = StringBuilder()
        items.forEach { sb.append(it.first).append('\n') }
        doc.replace(regionStart, regionEnd, sb.toString())
        var p = regionStart
        var caret = regionStart
        items.forEachIndexed { i, it ->
            val e = p + it.first.length
            doc.setSpan(ListSpan(com.temzit.notes.Block.Checklist.KIND_CHECK, it.second),
                p, (e + 1).coerceAtMost(doc.length), FP)
            if (i == insertAt) caret = p
            p = e + 1
        }
        return caret
    }

    /** Move [pos] to a line boundary where a whole-line item can be inserted:
     *  returns the offset of a line start. A mid-line caret splits the line
     *  (both halves keep their styles); a caret at the end of a non-empty line
     *  goes to the next line start. */
    private fun boundaryFor(doc: Editable, pos: Int): Int {
        val ls = lineStart(doc, pos)
        val le = lineEnd(doc, pos)
        return when {
            pos == ls -> ls
            pos == le -> if (le < doc.length) le + 1 else { doc.append('\n'); le + 1 }
            else -> { doc.insert(pos, "\n"); pos + 1 }
        }
    }

    private fun clearParaOn(doc: Editable, s: Int, e: Int) {
        for (c in listOf(ListSpan::class.java, HeadingSpan::class.java, QuoteSpan::class.java,
            ParaBoldSpan::class.java, ParaItalicSpan::class.java, ParaStrikeSpan::class.java))
            removeSpans(doc, c, s, e)
    }

    /** Insert an image/audio line at the caret. Returns the caret offset: the
     *  start of the line after the attachment (a trailing empty line is added
     *  when the attachment would be last, like the block editor's trailing
     *  text block). */
    fun insertAttachment(doc: Editable, pos: Int, span: Any): Int {
        val p = boundaryFor(doc, pos.coerceIn(0, doc.length))
        doc.insert(p, DocConverter.ATTACH.toString() + "\n")
        clearParaOn(doc, p, p + 2)
        // inline style spans that stretched over the insertion must not hold the placeholder
        for (c in listOf(android.text.style.StyleSpan::class.java, android.text.style.UnderlineSpan::class.java,
            android.text.style.StrikethroughSpan::class.java)) removeSpans(doc, c, p, p + 2)
        doc.setSpan(span, p, p + 1, F)
        val after = p + 2
        if (after >= doc.length) doc.append('\n')
        return after
    }

    /** Paste parsed blocks at [s, e) (the selection is replaced). A single
     *  plain paragraph goes inline; anything else becomes whole lines at the
     *  caret. Returns the caret offset after the pasted content. */
    fun insertBlocksAt(doc: Editable, s: Int, e: Int, blocks: List<Block>): Int {
        val a = minOf(s, e).coerceIn(0, doc.length)
        val z = maxOf(s, e).coerceIn(0, doc.length)
        if (z > a) doc.delete(a, z)
        val src = DocConverter.toDoc(blocks)
        val single = blocks.size == 1 && blocks[0] is Block.Text && !BlockOps.isStyled(blocks[0] as Block.Text)
        if (single) {
            val inline = SpannableStringBuilder(src, 0, src.length - 1) // drop terminator
            doc.insert(a, inline)
            return a + inline.length
        }
        val ls = lineStart(doc, a)
        val le = lineEnd(doc, a)
        val emptyLine = ls == le
        val p = boundaryFor(doc, a)
        doc.insert(p, src)
        var end = p + src.length
        if (emptyLine && p == ls && end < doc.length && doc[end] == '\n') {
            doc.delete(end, end + 1) // the empty line the caret was on is replaced
        }
        return (end - 1).coerceIn(0, doc.length) // caret at the end of the last pasted line
    }
}
