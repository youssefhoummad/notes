package com.temzit.notes.doc

import android.text.SpannableStringBuilder
import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.InlineStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stage 3: his Enter / Backspace / toggle rules ported from ListEditing and
 *  BlockOps to the single document. Every test ends in a block round trip so
 *  the saved format stays exact while editing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocEditingTest {

    private fun doc(blocks: List<Block>) = DocConverter.toDoc(blocks)
    private fun blocks(d: android.text.Editable) = DocConverter.toBlocks(d)

    private fun listDoc(kind: Int = Block.Checklist.KIND_CHECK, vararg items: String) =
        doc(listOf(Block.Checklist(items.map { CheckItem(it, false) }.toMutableList(), kind)))

    // ---------- Enter in lists ----------

    @Test
    fun enterSplitsItemAtCaret() {
        val d = listDoc(items = *arrayOf("ابcde"))
        // caret after 2 chars: insert newline like the IME would
        d.insert(2, "\n")
        val o = DocEditing.onNewlineInserted(d, 2)
        assertEquals(3, o.cursor)
        assertFalse(o.exitedEmptyItem)
        assertEquals(
            listOf(Block.Checklist(mutableListOf(CheckItem("اب", false), CheckItem("cde", false)))),
            blocks(d))
    }

    @Test
    fun enterAtItemStartOpensEmptyItemAbove() {
        val d = listDoc(items = *arrayOf("نص"))
        d.insert(0, "\n")
        val o = DocEditing.onNewlineInserted(d, 0)
        assertEquals(1, o.cursor)
        assertEquals(
            listOf(Block.Checklist(mutableListOf(CheckItem("", false), CheckItem("نص", false)))),
            blocks(d))
    }

    @Test
    fun enterOnEmptyItemExitsList() {
        val d = listDoc(items = *arrayOf("أول", ""))
        val p = 4 // start of the empty item line: "أول\n" is 0..3
        d.insert(p, "\n")
        val o = DocEditing.onNewlineInserted(d, p)
        assertTrue(o.exitedEmptyItem)
        assertEquals(listOf(
            Block.Checklist(mutableListOf(CheckItem("أول", false))),
            Block.Text("")), blocks(d))
    }

    // ---------- Enter in styled text ----------

    @Test
    fun enterAtEndOfHeadingMakesPlainLine() {
        val d = doc(listOf(Block.Text("عنوان", heading = 1)))
        val p = 5 // end of the heading text, before the terminator
        d.insert(p, "\n")
        val o = DocEditing.onNewlineInserted(d, p)
        assertEquals(p + 1, o.cursor)
        assertEquals(listOf(Block.Text("عنوان", heading = 1), Block.Text("")), blocks(d))
    }

    @Test
    fun enterMidHeadingKeepsBothLinesHeading() {
        val d = doc(listOf(Block.Text("عنوان طويل", heading = 2)))
        d.insert(5, "\n")
        DocEditing.onNewlineInserted(d, 5)
        assertEquals(listOf(Block.Text("عنوان\n طويل", heading = 2)), blocks(d))
    }

    @Test
    fun enterOnEmptyStyledLineExitsStyle() {
        // quote block, then Enter pressed on an empty second line
        val d = doc(listOf(Block.Text("اقتباس", quote = true), Block.Text("بعدها")))
        // simulate: cursor at end of quote line, Enter, Enter (empty line), Enter again
        val p1 = 6
        d.insert(p1, "\n")
        DocEditing.onNewlineInserted(d, p1)
        // now inside the quote; add an empty line and press Enter on it
        val p2 = p1 + 1 // start of new line
        d.insert(p2, "\n")
        val o = DocEditing.onNewlineInserted(d, p2)
        // the empty exit lines collapse; the text after is a plain paragraph
        val bs = blocks(d)
        assertEquals(2, bs.size)
        assertEquals(Block.Text("اقتباس", quote = true), bs[0])
        assertEquals(Block.Text("بعدها"), bs[1])
        assertEquals(d.indexOf("بعدها"), o.cursor)
    }

    // ---------- Backspace ----------

    @Test
    fun backspaceFirstItemBecomesPlainLine() {
        val d = listDoc(items = *arrayOf("نص", "ثانٍ"))
        val r = DocEditing.onBackspaceAtLineStart(d, 0)
        assertEquals(0, r) // note start: the first item just stops being a list item
        assertEquals(Block.Text("نص"), blocks(d)[0])
    }

    @Test
    fun backspaceLaterItemMergesIntoPrevious() {
        val d = listDoc(items = *arrayOf("أول", "ثانٍ"))
        val ls = d.indexOf("ثانٍ")
        val r = DocEditing.onBackspaceAtLineStart(d, ls)
        assertEquals(ls - 1, r)
        assertEquals(
            listOf(Block.Checklist(mutableListOf(CheckItem("أولثانٍ", false)))),
            blocks(d))
    }

    @Test
    fun backspaceEmptyItemDeletesTheLine() {
        val d = listDoc(items = *arrayOf("أول", ""))
        val ls = 4 // empty item line start
        val r = DocEditing.onBackspaceAtLineStart(d, ls)
        // his rule: the caret lands at the END of the previous row, so the
        // next delete keeps eating that row's text
        assertEquals(ls - 1, r)
        assertEquals(listOf(Block.Checklist(mutableListOf(CheckItem("أول", false)))), blocks(d))
    }

    @Test
    fun backspaceOnStyledLineClearsStyleKeepsText() {
        val d = doc(listOf(Block.Text("قبل"), Block.Text("عنوان", heading = 2, quote = true)))
        val ls = d.indexOf("عنوان")
        val r = DocEditing.onBackspaceAtLineStart(d, ls)
        assertEquals(ls, r)
        // styles cleared, text kept; two adjacent plain lines are one block
        assertEquals(listOf(Block.Text("قبل\nعنوان")), blocks(d))
    }

    @Test
    fun backspacePlainLineDefersToFramework() {
        val d = doc(listOf(Block.Text("قبل"), Block.Text("بعد")))
        val r = DocEditing.onBackspaceAtLineStart(d, d.indexOf("بعد"))
        assertEquals(-1, r)
    }

    // ---------- toggles ----------

    @Test
    fun setListConvertsAndTogglesOff() {
        val d = doc(listOf(Block.Text("أول\nثانٍ", heading = 1)))
        val kind = DocEditing.setList(d, 0, 6, Block.Checklist.KIND_BULLET)
        assertEquals(Block.Checklist.KIND_BULLET, kind)
        assertEquals(listOf(
            Block.Checklist(mutableListOf(CheckItem("أول", false), CheckItem("ثانٍ", false)), Block.Checklist.KIND_BULLET)),
            blocks(d))
        // same kind again: back to plain text (heading was cleared by the list)
        val off = DocEditing.setList(d, 0, 6, Block.Checklist.KIND_BULLET)
        assertNull(off)
        assertEquals(listOf(Block.Text("أول\nثانٍ")), blocks(d))
    }

    @Test
    fun setListRetypes() {
        val d = listDoc(Block.Checklist.KIND_BULLET, "أ", "ب")
        DocEditing.setList(d, 0, 3, Block.Checklist.KIND_NUMBER)
        assertEquals(listOf(
            Block.Checklist(mutableListOf(CheckItem("أ", false), CheckItem("ب", false)), Block.Checklist.KIND_NUMBER)),
            blocks(d))
    }

    @Test
    fun headingToggleOnOneLineOfMany() {
        val d = doc(listOf(Block.Text("أ\nب\nج")))
        DocEditing.setHeading(d, 2, 2, 1) // line "ب"
        assertEquals(listOf(
            Block.Text("أ"),
            Block.Text("ب", heading = 1),
            Block.Text("ج")), blocks(d))
    }

    @Test
    fun inlineToggleAddThenRemoveWithSplit() {
        val d = doc(listOf(Block.Text("كلمة عربية أخرى")))
        DocEditing.toggleInline(d, 0, 11, InlineStyles.BOLD)
        assertEquals(listOf(
            Block.Text("كلمة عربية أخرى", spans = mutableListOf(com.temzit.notes.StyleRange(0, 11, "b")))),
            blocks(d))
        // remove the middle: the span splits into two
        DocEditing.toggleInline(d, 5, 6, InlineStyles.BOLD)
        val t = blocks(d)[0] as Block.Text
        assertTrue(com.temzit.notes.InlineStyles.covered(t.spans, "b", 0, 5))
        assertFalse(com.temzit.notes.InlineStyles.covered(t.spans, "b", 5, 6))
        assertTrue(com.temzit.notes.InlineStyles.covered(t.spans, "b", 6, 11))
    }

    @Test
    fun clearParagraphStripsEverything() {
        val t = Block.Text("نص", heading = 2, bold = true, quote = true)
        t.spans.add(com.temzit.notes.StyleRange(0, 2, "u"))
        val d = doc(listOf(t))
        DocEditing.clearParagraph(d, 0, 1)
        assertEquals(listOf(Block.Text("نص")), blocks(d))
    }

    @Test
    fun listPrefixConverts() {
        val d = doc(listOf(Block.Text("- x")))
        DocEditing.applyListPrefix(d, 1) // the space after "-"
        assertEquals(listOf(
            Block.Checklist(mutableListOf(CheckItem("x", false)), Block.Checklist.KIND_BULLET)),
            blocks(d))
    }

    @Test
    fun numberPrefixConverts() {
        val d = doc(listOf(Block.Text("12. عنصر")))
        DocEditing.applyListPrefix(d, 3)
        assertEquals(listOf(
            Block.Checklist(mutableListOf(CheckItem("عنصر", false)), Block.Checklist.KIND_NUMBER)),
            blocks(d))
    }

    @Test
    fun terminatorIsEnforced() {
        val d = SpannableStringBuilder("نص")
        DocEditing.ensureTerminator(d)
        assertEquals("نص\n", d.toString())
    }
}
