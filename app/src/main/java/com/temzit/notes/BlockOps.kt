package com.temzit.notes

/**
 * Uniform block-model operations: ONE set of Enter / Backspace / toggle rules
 * shared by paragraphs, headings, quotes and lists, instead of per-case
 * exceptions. Pure functions over blocks and text so every rule is unit-tested.
 */
object BlockOps {

    /** Paragraph-level styles a text block can carry. */
    fun isStyled(b: Block.Text): Boolean =
        b.heading > 0 || b.quote || b.bold || b.italic || b.strike

    /** Split math for leaving a styled block by pressing Enter on an empty
     *  line: [text] is the block content, [p] the index of the newline that
     *  ends the empty line. The empty exit lines are removed from both sides. */
    fun splitExit(text: String, p: Int): Pair<String, String> {
        val before = text.substring(0, if (p > 0) p - 1 else 0).trimEnd('\n')
        val after = text.substring((p + 1).coerceAtMost(text.length)).trimStart('\n')
        return before to after
    }

    data class EnterOutcome(
        val pieces: List<Block.Text>,
        val structural: Boolean,
        val focusPiece: Int = -1)

    /** Uniform Enter for a text block, called after a newline was inserted at
     *  [p] (the block's text already contains it). Headings and quotes share
     *  this exact rule: Enter on an empty line exits the style - the text
     *  before stays styled, what follows becomes a plain paragraph, and the
     *  empty exit lines are deleted. Plain paragraphs keep the newline. */
    fun enterOnText(b: Block.Text, p: Int): EnterOutcome {
        if (!isStyled(b)) return EnterOutcome(listOf(b), structural = false)
        val text = b.text
        // Enter at the very END of a heading: the heading keeps its text and
        // the new line below is a NORMAL paragraph (his rule, v50). The
        // empty-line exit below still wins when the cursor line was empty.
        if (b.heading > 0 && p == text.length - 1 && text[p] == '\n' &&
            p > 0 && text[p - 1] != '\n') {
            val head = text.substring(0, p)
            val pieces = listOf(
                Block.Text(head, b.heading, b.bold, b.italic, b.strike,
                    InlineStyles.slice(b.spans, 0, head.length), b.quote),
                Block.Text(""))
            return EnterOutcome(pieces, structural = true, focusPiece = 1)
        }
        // exit only when the line the cursor was on was EMPTY: the character
        // before the new newline is a newline (or start) AND the one after it is a
        // newline (or end). Enter in front of existing text is a plain newline.
        if (p !in text.indices || (p > 0 && text[p - 1] != '\n') ||
            (p + 1 < text.length && text[p + 1] != '\n')) {
            return EnterOutcome(listOf(b), structural = false)
        }
        val (before, after) = splitExit(text, p)
        val pieces = mutableListOf<Block.Text>()
        if (before.isNotEmpty()) {
            pieces.add(Block.Text(before, b.heading, b.bold, b.italic, b.strike,
                InlineStyles.slice(b.spans, 0, before.length), b.quote))
        }
        val normal = Block.Text(after,
            spans = InlineStyles.slice(b.spans, text.length - after.length, text.length))
        pieces.add(normal)
        return EnterOutcome(pieces, structural = true, focusPiece = pieces.indexOf(normal))
    }

    /** Uniform Backspace at the very start of a text block: a styled block
     *  first turns back into a plain paragraph (styles cleared, text kept).
     *  Returns true when it cleared a style. */
    fun clearParagraphStyles(b: Block.Text): Boolean {
        if (!isStyled(b)) return false
        b.heading = 0
        b.quote = false
        b.bold = false
        b.italic = false
        b.strike = false
        return true
    }

    /** Convert the paragraph(s) covering [selS, selE) of a text block into a
     *  checklist of [kind], one item per non-empty line. Every character of
     *  the original text ends up in the returned pieces (no lost words). */
    fun convertToList(b: Block.Text, text: String, selS: Int, selE: Int, kind: Int): List<Block> {
        var s = selS.coerceIn(0, text.length)
        var e = selE.coerceIn(0, text.length)
        if (s > e) { val t = s; s = e; e = t }
        val nl = if (s == 0) -1 else text.lastIndexOf('\n', s - 1)
        val start = if (nl < 0) 0 else nl + 1
        val end = text.indexOf('\n', e).let { if (it < 0) text.length else it }
        val lines = text.substring(start, end).split('\n').filter { it.isNotEmpty() }
        val items = if (lines.isEmpty()) mutableListOf(CheckItem("", false))
                    else lines.map { CheckItem(it, false) }.toMutableList()
        val (beforeEnd, afterStart) = InlineStyles.splitEdges(text, start, end)
        val out = mutableListOf<Block>()
        val before = text.substring(0, beforeEnd)
        if (before.isNotEmpty()) {
            out.add(Block.Text(before, b.heading, b.bold, b.italic, b.strike,
                InlineStyles.slice(b.spans, 0, beforeEnd), b.quote))
        }
        out.add(Block.Checklist(items, kind))
        val after = text.substring(afterStart)
        if (after.isNotEmpty()) {
            out.add(Block.Text(after, b.heading, b.bold, b.italic, b.strike,
                InlineStyles.slice(b.spans, afterStart, text.length), b.quote))
        }
        return out
    }
}
