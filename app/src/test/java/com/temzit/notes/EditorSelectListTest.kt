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

    private fun fakeMode() = object : android.view.ActionMode() {
        override fun setTitle(t: CharSequence?) {}
        override fun setTitle(r: Int) {}
        override fun setSubtitle(t: CharSequence?) {}
        override fun setSubtitle(r: Int) {}
        override fun setCustomView(v: View?) {}
        override fun invalidate() {}
        override fun finish() {}
        override fun getMenu(): android.view.Menu? = null
        override fun getTitle(): CharSequence? = null
        override fun getSubtitle(): CharSequence? = null
        override fun getCustomView(): View? = null
        override fun getMenuInflater(): android.view.MenuInflater? = null
    }

    /** What a long-press does: Android starts the native selection action mode. */
    private fun longPressSelect(et: EditText, s: Int, e: Int): Boolean {
        et.requestFocus(); et.setSelection(s, e)
        val shown = et.customSelectionActionModeCallback.onCreateActionMode(fakeMode(), org.robolectric.fakes.RoboMenu(act))
        settle()
        return shown
    }

    private fun layoutWindow(): android.widget.FrameLayout {
        val dv = act.window.decorView as android.widget.FrameLayout
        dv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
        dv.layout(0, 0, 1080, 1920)
        return dv
    }

    @Test fun longPressSelectionBecomesCrossBlockAndRefusesNativeHandles() {
        load(Block.Text("Title"), Block.Text("paragraph here"), Block.Checklist(mutableListOf(CheckItem("item", false)), Block.Checklist.KIND_BULLET))
        val p = child(1) as EditText
        assertTrue("the native mode must start (refusing it drops the selection on a real phone)", longPressSelect(p, 0, 9))
        assertTrue(act.cross.active)
        assertEquals("paragraph", act.cross.selectedText())
        assertEquals(0, p.selectionStart); assertEquals(9, p.selectionEnd)   // style toolbar still sees it
        act.cross.moveEnd(true, 0, 2)
        act.cross.moveEnd(false, 2, 2)
        assertEquals("tle\nparagraph here\nit", act.cross.selectedText())
    }

    @Test fun movingCaretEndsSingleFieldSelection() {
        three()
        val a = child(0) as EditText
        longPressSelect(a, 0, 5)
        assertTrue(act.cross.active)
        a.setSelection(2)
        settle()
        assertFalse(act.cross.active)
    }

    @Test fun pasteReplacesSelectionAcrossBlocks() {
        three()
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(null, "X"))
        act.cross.selectAll()
        act.cross.moveEnd(true, 0, 6); act.cross.moveEnd(false, 2, 1)
        act.cross.paste()
        settle()
        assertFalse(act.cross.active)
        assertTrue(shape(), shape().startsWith("T(alpha "))
        assertFalse(shape(), shape().contains("beta"))
    }

    @Test fun fingerPositionMapsToTheRightBlock() {
        three()
        layoutWindow()
        val et = act.cross.fields()[2]
        val loc = IntArray(2); et.getLocationOnScreen(loc)
        assertTrue(et.height > 0 && et.layout != null)
        assertEquals(2, act.cross.locate(loc[0] + 5f, loc[1] + et.height / 2f)!!.first)
    }

    @Test fun realTouchEventsOnTheHandlesCrossBlocks() {
        load(Block.Text("Title"), Block.Text("paragraph here"), Block.Checklist(mutableListOf(CheckItem("item", false)), Block.Checklist.KIND_BULLET))
        val dv = layoutWindow()
        longPressSelect(child(1) as EditText, 0, 9)
        layoutWindow()
        val handles = (0 until dv.childCount).map { dv.getChildAt(it) }.filter { it.javaClass.simpleName == "Handle" }
        assertEquals(2, handles.size)
        val (startH, endH) = handles
        val fields = act.cross.fields()
        fun center(et: EditText): FloatArray { val l = IntArray(2); et.getLocationOnScreen(l); return floatArrayOf(l[0] + 20f, l[1] + et.height / 2f) }
        fun drag(h: View, to: FloatArray) {
            val t = android.os.SystemClock.uptimeMillis()
            val y = to[1] + h.width * 0.9f
            h.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, to[0], y, 0))
            h.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_MOVE, to[0], y, 0))
            h.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 40, android.view.MotionEvent.ACTION_UP, to[0], y, 0))
        }
        drag(endH, center(fields[2]))
        assertEquals("paragraph here\nitem", act.cross.selectedText())
        drag(startH, center(fields[0]))
        val sel = act.cross.selectedText()
        assertTrue(sel, sel.endsWith("\nparagraph here\nitem") && sel.lines().size == 3)
    }

    @Test fun longListItemWrapsInsteadOfScrollingSideways() {
        load(Block.Checklist(mutableListOf(CheckItem("word ".repeat(60), false)), Block.Checklist.KIND_BULLET))
        val et = child(0).findViewById<LinearLayout>(R.id.checkItems).getChildAt(0).findViewById<EditText>(R.id.editText)
        assertEquals(Int.MAX_VALUE, et.maxLines)
        assertFalse(et.isHorizontallyScrollingForTest())
        // single-line mode is what made long items scroll sideways
        val f = android.widget.TextView::class.java.getDeclaredField("mSingleLine"); f.isAccessible = true
        assertFalse("still single-line", f.getBoolean(et))
        // Enter must stay "done" (adds the next item), not a newline key
        assertEquals(0, et.inputType and android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        assertEquals(EditorInfo.IME_ACTION_DONE, et.imeOptions and EditorInfo.IME_MASK_ACTION)
    }

    private fun EditText.isHorizontallyScrollingForTest(): Boolean =
        android.widget.TextView::class.java.getMethod("getHorizontallyScrolling").invoke(this) as Boolean

    @Test fun realLongClickSelectsAndShowsCrossBlockHandles() {
        load(Block.Text("Title"), Block.Text("paragraph here"), Block.Checklist(mutableListOf(CheckItem("item", false)), Block.Checklist.KIND_BULLET))
        layoutWindow()
        val p = child(1) as EditText
        p.requestFocus()
        val l = IntArray(2); p.getLocationOnScreen(l)
        val t = android.os.SystemClock.uptimeMillis()
        p.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, 5f, p.height / 2f, 0))
        p.performLongClick(5f, p.height / 2f)
        p.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 600, android.view.MotionEvent.ACTION_UP, 5f, p.height / 2f, 0))
        settle()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        println("longclick: active=" + act.cross.active + " sel=" + act.cross.selectedText() + " native=" + p.selectionStart + ".." + p.selectionEnd)
        assertTrue("long click must select", act.cross.active)
        assertTrue(act.cross.selectedText().isNotEmpty())
    }
}
