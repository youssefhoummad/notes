package com.temzit.notes.doc

import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.Lang
import com.temzit.notes.TestKit
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regression for 1.80-test ghosts: deleting a checklist row left extra
 *  checkboxes on the last (empty add) row. A stored task note keeps a
 *  trailing empty item, so every load includes it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GhostBoxTest {

    private lateinit var v: SingleSurfaceEditText

    @Before
    fun setUp() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        v = SingleSurfaceEditText(TestKit.app)
        v.bindRender(0)
        v.moveCheckedToBottom = true
    }

    private fun load(items: List<Pair<String, Boolean>>) {
        v.setBlocks(listOf(Block.Checklist(
            items.map { CheckItem(it.first, it.second) }.toMutableList(),
            Block.Checklist.KIND_CHECK)))
    }

    private fun toggle(text: String) {
        val s = v.text!!.toString()
        val off = s.indexOf(text)
        val ls = s.lastIndexOf('\n', off - 1).let { if (it < 0) 0 else it + 1 }
        val sp = v.text!!.getSpans(ls, ls + 1, ListSpan::class.java).first()
        v.toggleCheck(sp, ls)
    }

    /** (line start, line text, ListSpan count overlapping the line) */
    private fun lineSpans(): List<Triple<Int, String, Int>> {
        val s = v.text!!.toString()
        val out = mutableListOf<Triple<Int, String, Int>>()
        var ls = 0
        while (ls <= s.length) {
            val le = s.indexOf('\n', ls).let { if (it < 0) s.length else it }
            val qe = if (le < s.length) le + 1 else s.length
            val n = v.text!!.getSpans(ls, qe, ListSpan::class.java).size
            out.add(Triple(ls, s.substring(ls, le), n))
            if (le >= s.length) break
            ls = le + 1
        }
        return out
    }

    private fun assertAtMostOneBoxPerLine() {
        val bad = lineSpans().filter { it.third > 1 }
        assertTrue("ghost boxes: $bad in ${lineSpans()}", bad.isEmpty())
    }

    @Test
    fun backspaceMergingAFilledRowLeavesNoGhosts() {
        load(listOf("أ" to false, "ب" to false, "ج" to false, "" to false))
        // cursor at the very start of "ج": backspace merges it into "ب"
        val ls = v.text!!.toString().indexOf("ج")
        v.setSelection(ls)
        v.backspaceAtLineStart()
        assertAtMostOneBoxPerLine()
    }

    @Test
    fun backspaceDeletingTheEmptyAddRowLeavesNoGhosts() {
        load(listOf("أ" to false, "ب" to false, "" to false))
        val s = v.text!!.toString()
        v.setSelection(s.length) // inside the trailing empty item
        v.backspaceAtLineStart()
        assertAtMostOneBoxPerLine()
    }

    @Test
    fun sinkThenDeleteRowsLeavesNoGhosts() {
        load(listOf("أ" to false, "ب" to false, "ج" to false, "د" to false, "" to false))
        toggle("ب") // sinks below the add row
        assertAtMostOneBoxPerLine()
        // delete the row that now holds "ج" (merge path)
        val lsJ = v.text!!.toString().indexOf("ج")
        v.setSelection(lsJ)
        v.backspaceAtLineStart()
        assertAtMostOneBoxPerLine()
        // delete the empty add row (empty-line path)
        val after = v.text!!.toString()
        v.setSelection(after.length)
        v.backspaceAtLineStart()
        assertAtMostOneBoxPerLine()
    }

    @Test
    fun typingANewItemYieldsExactlyOneBox() {
        load(listOf("أ" to false, "" to false))
        // type into the trailing empty item, like the keyboard does
        val s = v.text!!.toString()
        val addRow = s.lastIndexOf('\n', s.length - 2) + 1
        v.setSelection(addRow)
        v.text!!.insert(addRow, "x")
        assertAtMostOneBoxPerLine()
        val line = lineSpans().first { it.second == "x" }
        assertEquals(1, line.third)
    }

    @Test
    fun enterThenBackspaceOnTheNewRowLeavesNoGhosts() {
        load(listOf("أ" to false, "ب" to false, "" to false))
        // Enter at the end of "ب" creates a fresh empty item, then backspace
        // at its start deletes it again
        val endB = v.text!!.toString().indexOf("ب") + 1
        v.setSelection(endB)
        v.text!!.insert(endB, "\n")
        assertAtMostOneBoxPerLine()
        v.setSelection(endB + 1)
        v.backspaceAtLineStart()
        assertAtMostOneBoxPerLine()
    }

    @Test
    fun deletingTheEmptyAddRowPutsCursorAtEndOfPreviousRow() {
        load(listOf("أ" to false, "ب" to false, "" to false))
        // text is "أ\nب\n\n": the empty add row starts at index 4
        val s = v.text!!.toString()
        val addRow = s.lastIndexOf('\n', s.length - 2) + 1
        v.setSelection(addRow)
        v.backspaceAtLineStart()
        assertEquals("أ\nب\n", v.text!!.toString())
        // caret sits right after the last character of "ب" (before its newline)
        assertEquals(3, v.selectionStart)
    }

    @Test
    fun deletingAMiddleEmptyRowPutsCursorAtEndOfPreviousRow() {
        load(listOf("أ" to false, "" to false, "ب" to false, "" to false))
        // text is "أ\n\nب\n\n": the middle empty row starts at index 2
        v.setSelection(2)
        v.backspaceAtLineStart()
        assertEquals("أ\nب\n\n", v.text!!.toString())
        // caret at the end of "أ": a further delete eats its character
        assertEquals(1, v.selectionStart)
        v.text!!.delete(0, 1) // what the framework does on the next delete key
        assertEquals("\nب\n\n", v.text!!.toString())
        assertAtMostOneBoxPerLine()
    }
}
