package com.temzit.notes.doc

import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.Lang
import com.temzit.notes.TestKit
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Task notes: a checked item sinks to the bottom of its list, an unchecked
 *  item rises back above the done ones. No device involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CheckedSinkTest {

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

    private fun items(): List<Pair<String, Boolean>> {
        val b = v.toBlocks().filterIsInstance<Block.Checklist>().first()
        return b.items.map { it.text to it.done }
    }

    private fun toggle(text: String) {
        val s = v.text!!.toString()
        val off = s.indexOf(text)
        val ls = s.lastIndexOf('\n', off - 1).let { if (it < 0) 0 else it + 1 }
        val sp = v.text!!.getSpans(ls, ls + 1, ListSpan::class.java).first()
        v.toggleCheck(sp, ls)
    }

    @Test
    fun checkingMiddleItemSinksItToTheBottom() {
        load(listOf("أ" to false, "ب" to false, "ج" to false))
        toggle("ب")
        assertEquals(listOf("أ" to false, "ج" to false, "ب" to true), items())
    }

    @Test
    fun checkingGoesBelowAlreadyDoneItems() {
        load(listOf("أ" to false, "ب" to false, "ج" to true))
        toggle("أ")
        assertEquals(listOf("ب" to false, "ج" to true, "أ" to true), items())
    }

    @Test
    fun uncheckingRisesBackAboveDoneItems() {
        load(listOf("أ" to false, "ب" to true, "ج" to true))
        toggle("ج")
        assertEquals(listOf("أ" to false, "ج" to false, "ب" to true), items())
    }

    @Test
    fun checkingFirstOfTwo() {
        load(listOf("أ" to false, "ب" to false))
        toggle("أ")
        assertEquals(listOf("ب" to false, "أ" to true), items())
    }

    @Test
    fun singleItemDoesNotMove() {
        load(listOf("أ" to false))
        toggle("أ")
        assertEquals(listOf("أ" to true), items())
    }

    @Test
    fun checkingLastItemStays() {
        load(listOf("أ" to false, "ب" to false))
        toggle("ب")
        assertEquals(listOf("أ" to false, "ب" to true), items())
    }

    @Test
    fun checkAllThenUncheckAllKeepsRelativeOrder() {
        load(listOf("أ" to false, "ب" to false, "ج" to false))
        toggle("أ"); toggle("ب"); toggle("ج")
        assertEquals(listOf("أ" to true, "ب" to true, "ج" to true), items())
        toggle("ب")
        assertEquals(listOf("ب" to false, "أ" to true, "ج" to true), items())
    }

    @Test
    fun plainNotesDoNotSink() {
        v.moveCheckedToBottom = false
        load(listOf("أ" to false, "ب" to false))
        toggle("أ")
        assertEquals(listOf("أ" to true, "ب" to false), items())
    }
}
