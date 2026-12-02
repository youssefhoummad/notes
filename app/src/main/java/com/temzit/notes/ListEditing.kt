package com.temzit.notes

/**
 * Pure block-list editing operations (Enter/Backspace on checklist items and at
 * the start of text blocks). Each function mutates [blocks] and reports where
 * the cursor should go; all view work stays in the editor.
 */
object ListEditing {
    const val FOCUS_BLOCK_ITSELF = -2
    const val NO_FOCUS = -1

    fun lineStart(s: CharSequence, pos: Int): Int {
        var i = pos
        while (i > 0 && s[i - 1] != '\n') i--
        return i
    }

    /** The space just typed at [sp] completes a list shortcut at the start of its
     *  line: "1." / "12." (numbered) or "-" / "*" / "•" (bullet). Returns the
     *  list kind, or null when it is an ordinary space. */
    fun listPrefixKind(s: CharSequence, sp: Int): Int? {
        val ls = lineStart(s, sp)
        val pre = s.subSequence(ls, sp).toString()
        if (pre == "-" || pre == "*" || pre == "\u2022") return Block.Checklist.KIND_BULLET
        if (pre.length in 2..4 && pre.endsWith(".") &&
            pre.dropLast(1).all { it in '0'..'9' || it in '\u0660'..'\u0669' }) return Block.Checklist.KIND_NUMBER
        return null
    }

    data class Outcome(
        val focusBlock: Int,
        val focusItem: Int,
        val sel: Int = -1,
        val focusTitle: Boolean = false,
        val consumed: Boolean = true
    )

    /** Enter on checklist item [ii] of [list]. [caret] is the cursor offset in
     *  the item (-1 = unknown, treated as end of text). */
    fun enterOnItem(blocks: MutableList<Block>, noteType: Int, list: Block.Checklist, ii: Int, caret: Int = -1): Outcome {
        val item = list.items[ii]
        if (item.text.isBlank()) {
            // Enter on an empty item: leave the list
            if (noteType == Note.TYPE_TASK) {
                list.items.removeAt(ii)
                val bi = blocks.indexOf(list)
                if (list.items.isEmpty() && bi >= 0) blocks.removeAt(bi)
                return Outcome(NO_FOCUS, NO_FOCUS, focusTitle = true)
            }
            return Outcome(exitListAt(blocks, list, ii), FOCUS_BLOCK_ITSELF, sel = 0)
        }
        val blockIndex = blocks.indexOf(list)
        val c = if (caret in 0 until item.text.length) caret else item.text.length
        val tail = item.text.substring(c)
        item.text = item.text.substring(0, c)
        list.items.add(ii + 1, CheckItem(tail, false))
        return Outcome(blockIndex, ii + 1, sel = 0)
    }

    /** Removes empty item [ii] from [list] and puts a plain paragraph exactly
     *  where the item was: above the list when it was the first item, below it
     *  when it was the last, and in the middle (splitting the list in two)
     *  otherwise. Reuses an adjacent empty paragraph instead of stacking a new
     *  one. Returns the index of the paragraph block. */
    private fun exitListAt(blocks: MutableList<Block>, list: Block.Checklist, ii: Int): Int {
        val bi = blocks.indexOf(list).let { if (it < 0) blocks.size else it }
        val after = if (ii + 1 < list.items.size) list.items.subList(ii + 1, list.items.size).toMutableList() else mutableListOf()
        val wasFirst = ii == 0
        while (list.items.size > ii) list.items.removeAt(list.items.size - 1)
        if (wasFirst) {
            // list = items after the removed one (the original list object keeps them)
            list.items.addAll(after)
            if (list.items.isEmpty()) {
                blocks.removeAt(bi)
                return placeParagraph(blocks, bi)
            }
            return placeParagraph(blocks, bi)
        }
        // items before stay in [list]; the paragraph goes right after it
        var at = bi + 1
        if (after.isNotEmpty()) {
            blocks.add(at, Block.Checklist(after, list.kind))
        }
        return placeParagraph(blocks, at)
    }

    /** Ensure a plain empty paragraph sits at [at] (reusing an empty one there). */
    private fun placeParagraph(blocks: MutableList<Block>, at: Int): Int {
        val existing = blocks.getOrNull(at)
        if (existing is Block.Text && existing.text.isEmpty() && !BlockOps.isStyled(existing)) return at
        blocks.add(at.coerceIn(0, blocks.size), Block.Text(""))
        return at.coerceIn(0, blocks.size - 1)
    }

    /** Convert checklist item [ii] into a plain text block where the item sat.
     *  Only used for the FIRST item (ii == 0), so the paragraph goes above the
     *  rest of the list and order is preserved. */
    fun replaceItemWithBlock(blocks: MutableList<Block>, list: Block.Checklist, ii: Int): Int {
        val item = list.items[ii]
        list.items.removeAt(ii)
        var bi = blocks.indexOf(list)
        if (list.items.isEmpty() && bi >= 0) blocks.removeAt(bi)
        if (bi < 0) bi = 0
        if (bi > blocks.size) bi = blocks.size
        blocks.add(bi, Block.Text(item.text))
        return bi
    }

    /** Backspace at the start of checklist item [ii] of [list]. */
    fun backspaceOnItem(blocks: MutableList<Block>, noteType: Int, list: Block.Checklist, ii: Int): Outcome {
        val item = list.items[ii]
        if (item.text.isNotBlank()) {
            if (ii > 0) {
                // merge into the previous item (no reordering, no lost text)
                val prev = list.items[ii - 1]
                val junction = prev.text.length
                prev.text = prev.text + item.text
                list.items.removeAt(ii)
                return Outcome(blocks.indexOf(list), ii - 1, sel = junction)
            }
            if (noteType == Note.TYPE_NOTE) {
                return Outcome(replaceItemWithBlock(blocks, list, ii), FOCUS_BLOCK_ITSELF, sel = 0)
            }
            // task list, first item with text: never delete the user's text
            return Outcome(blocks.indexOf(list), 0, sel = 0)
        }
        // empty item: just remove it
        list.items.removeAt(ii)
        if (list.items.isEmpty()) {
            // removing the last item removes the whole list block
            var bi = blocks.indexOf(list)
            if (bi >= 0) blocks.removeAt(bi)
            if (noteType == Note.TYPE_NOTE) {
                if (bi < 0) bi = 0
                if (bi >= blocks.size) bi = blocks.size
                if (bi >= blocks.size || blocks[bi] !is Block.Text) {
                    blocks.add(bi, Block.Text(""))
                }
                return Outcome(bi, FOCUS_BLOCK_ITSELF)
            }
            return Outcome(NO_FOCUS, NO_FOCUS)
        }
        // item removed but the list survives: cursor to the end of the previous
        // item (start of the first item when ii was 0)
        val target = if (ii > 0) ii - 1 else 0
        return Outcome(blocks.indexOf(list), target,
            sel = if (ii > 0) list.items[target].text.length else 0)
    }

    /** Backspace at the very start of the text block at [index]: delete it when
     *  empty, or merge it into the previous text block. */
    fun backspaceAtTextStart(blocks: MutableList<Block>, index: Int): Outcome {
        if (index <= 0) return Outcome(NO_FOCUS, NO_FOCUS, consumed = false)
        val b = blocks.getOrNull(index) as? Block.Text ?: return Outcome(NO_FOCUS, NO_FOCUS, consumed = false)
        val prev = blocks.getOrNull(index - 1) ?: return Outcome(NO_FOCUS, NO_FOCUS, consumed = false)
        if (b.text.isEmpty()) {
            // stray empty block: remove it and focus the end of the previous block
            blocks.removeAt(index)
            val fb = index - 1
            val fi = when (val blk = blocks.getOrNull(fb)) {
                is Block.Text -> FOCUS_BLOCK_ITSELF
                is Block.Checklist -> blk.items.size - 1
                else -> NO_FOCUS
            }
            return Outcome(fb, fi)
        }
        if (prev is Block.Text) {
            // merge into the previous paragraph block
            val junction = prev.text.length
            prev.text = prev.text + b.text
            b.spans.forEach { prev.spans.add(StyleRange(it.start + junction, it.end + junction, it.kind)) }
            blocks.removeAt(index)
            return Outcome(index - 1, FOCUS_BLOCK_ITSELF, sel = junction)
        }
        return Outcome(NO_FOCUS, NO_FOCUS, consumed = false)
    }
}
