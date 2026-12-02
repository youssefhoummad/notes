package com.temzit.notes

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Select All across blocks, extending the selection into other blocks, and the
 *  "1. " / "- " list shortcuts, on the real EditorActivity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorSelectListTest {
    private lateinit var act: EditorActivity

    @Before
    fun setUp() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("notes3.db")
        act = Robolectric.buildActivity(EditorActivity::class.java, Intent(ctx, EditorActivity::class.java)).setup().get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (try { act.note; true } catch (_: UninitializedPropertyAccessException) { false }) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()
    private fun load(vararg blocks: Block) {
        act.note.blocks = blocks.toMutableList()
        act.restoring = true; act.rebuildBlocks(); act.restoring = false
    }
    private fun child(i: Int): View = act.blocksContainer.getChildAt(i)
    private fun ic(et: EditText) = et.onCreateInputConnection(EditorInfo())!!
    private fun type(et: EditText, s: String) { et.requestFocus(); et.setSelection(et.text.length); s.forEach { ic(et).commitText(it.toString(), 1) }; settle() }
    private fun shape() = act.note.blocks.joinToString("|") { b ->
        when (b) {
            is Block.Text -> "T(" + b.text.replace("\n", "\\n") + ")"
            is Block.Checklist -> "L" + b.kind + "[" + b.items.joinToString(",") { it.text } + "]"
            else -> "?"
        }
    }

    // ---- list shortcuts ----
    @Test fun numberedShortcut() {
        load(Block.Text(""))
        type(child(0) as EditText, "1. ")
        assertEquals("L${Block.Checklist.KIND_NUMBER}[]|T()", shape().replace("[]", "[]"))
    }

    @Test fun numberedThenText() {
        load(Block.Text(""))
        val et = child(0) as EditText
        type(et, "1. ")
        val item = child(0).findViewById<LinearLayout>(R.id.checkItems).getChildAt(0).findViewById<EditText>(R.id.editText)
        assertTrue(item.isFocused)
        type(item, "hello")
        assertTrue(shape(), shape().startsWith("L${Block.Checklist.KIND_NUMBER}[hello]"))
    }

    @Test fun bulletDash() {
        load(Block.Text(""))
        type(child(0) as EditText, "- ")
        assertTrue(shape(), shape().startsWith("L${Block.Checklist.KIND_BULLET}["))
    }

    @Test fun bulletStar() {
        load(Block.Text(""))
        type(child(0) as EditText, "* ")
        assertTrue(shape(), shape().startsWith("L${Block.Checklist.KIND_BULLET}["))
    }

    @Test fun shortcutOnSecondLineKeepsTextAbove() {
        load(Block.Text("first"))
        type(child(0) as EditText, "\n1. ")
        assertTrue(shape(), shape().startsWith("T(first)|L${Block.Checklist.KIND_NUMBER}["))
    }

    @Test fun ordinarySpacesAreUntouched() {
        load(Block.Text(""))
        type(child(0) as EditText, "a - b 1. c ")
        assertEquals("T(a - b 1. c )", shape())
        load(Block.Text("x"))
        type(child(0) as EditText, " - ")
        assertEquals("T(x - )", shape())
    }

    @Test fun dashWordIsNotAList() {
        load(Block.Text(""))
        type(child(0) as EditText, "-5 ")
        assertEquals("T(-5 )", shape())
    }

    // ---- cross-block selection ----
    private fun three() = load(Block.Text("alpha beta"), Block.Checklist(mutableListOf(CheckItem("one", false), CheckItem("two", false)), Block.Checklist.KIND_BULLET), Block.Text("gamma"))

    @Test fun selectAllFromContextMenuSelectsEveryBlock() {
        three()
        val et = child(0) as EditText
        et.requestFocus()
        assertTrue((et as PasteEditText).onTextContextMenuItem(android.R.id.selectAll))
        settle()
        assertTrue(act.cross.active)
        assertEquals("alpha beta\none\ntwo\ngamma", act.cross.selectedText())
    }

    @Test fun handlesExtendAndShrinkAcrossBlocks() {
        three()
        val a = child(0) as EditText
        a.requestFocus(); a.setSelection(6, 10)   // "beta"
        act.cross.extendFrom(a)
        assertEquals("beta", act.cross.selectedText())
        act.cross.moveEnd(false, 2, 2)            // end handle down into list item "two"
        assertEquals("beta\none\ntw", act.cross.selectedText())
        act.cross.moveEnd(false, 3, 5)            // down into the last paragraph
        assertEquals("beta\none\ntwo\ngamma", act.cross.selectedText())
        act.cross.moveEnd(true, 0, 0)             // start handle up/left to the very start
        assertEquals("alpha beta\none\ntwo\ngamma", act.cross.selectedText())
        act.cross.moveEnd(true, 1, 1)             // and back down: shrinks
        assertEquals("ne\ntwo\ngamma", act.cross.selectedText())
    }

    @Test fun endsNeverCross() {
        three()
        act.cross.selectAll()
        act.cross.moveEnd(true, 3, 5)
        act.cross.moveEnd(false, 0, 1)
        assertEquals("", act.cross.selectedText().replace("\n", ""))
    }

    @Test fun copyAndCutAcrossBlocks() {
        three()
        act.cross.selectAll()
        act.cross.moveEnd(true, 0, 6)             // from "beta"
        act.cross.moveEnd(false, 2, 1)            // to "t" of "two"
        act.cross.copy()
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("beta\none\nt", cm.primaryClip!!.getItemAt(0).text.toString())
        act.cross.cut()
        settle()
        assertFalse(act.cross.active)
        assertEquals("T(alpha )|L${Block.Checklist.KIND_BULLET}[,wo]|T(gamma)", shape())
    }

    @Test fun highlightNeverLeaksIntoTheModel() {
        three()
        act.cross.selectAll()
        settle()
        assertEquals("T(alpha beta)|L${Block.Checklist.KIND_BULLET}[one,two]|T(gamma)", shape())
        assertTrue((act.note.blocks[0] as Block.Text).spans.isEmpty())
        act.cross.end()
        assertFalse(act.cross.active)
        assertEquals(0, (child(0) as EditText).text.getSpans(0, 10, android.text.style.BackgroundColorSpan::class.java).size)
    }

    @Test fun tapOnTextEndsSelection() {
        three()
        act.cross.selectAll()
        act.rebuildBlocks()
        assertFalse(act.cross.active)
    }
}
