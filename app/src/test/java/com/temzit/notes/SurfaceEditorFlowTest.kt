package com.temzit.notes

import android.content.Intent
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.temzit.notes.doc.AudioAttachSpan
import com.temzit.notes.doc.SingleSurfaceEditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real SurfaceEditorActivity under Robolectric; typing goes through the
 *  same InputConnection an IME uses. No device or emulator involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SurfaceEditorFlowTest {
    private lateinit var act: SurfaceEditorActivity
    private lateinit var s: SingleSurfaceEditText
    private lateinit var ic: InputConnection

    @Before
    fun setUp() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("notes3.db")
        act = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(ctx, SurfaceEditorActivity::class.java)).setup().get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (act.findViewById<android.widget.TextView>(R.id.metaDate).text.isNotEmpty()) break // loading finished
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        s = act.findViewById(R.id.surface)
        ic = s.onCreateInputConnection(EditorInfo())!!
    }

    private fun load(vararg b: Block) {
        s.setBlocks(b.toList())
        s.requestFocus()
        s.setSelection(0)
        ic = s.onCreateInputConnection(EditorInfo())!! // a new connection, like the IME restart after setText
    }

    private fun type(t: String) { ic.commitText(t, 1); shadowOf(Looper.getMainLooper()).idle() }
    private fun saved(): List<Block> { act.syncNote(); return act.note.blocks }

    @Test
    fun typingPlainTextSavesOneBlock() {
        load(Block.Text(""))
        type("مرحبا")
        assertEquals(listOf<Block>(Block.Text("مرحبا")), saved())
    }

    @Test
    fun enterInChecklistMakesNextItemAndEmptyEnterExits() {
        load(Block.Checklist(mutableListOf(CheckItem("أ", false)), Block.Checklist.KIND_CHECK))
        s.setSelection(1)
        type("\n")
        type("ب")
        var b = saved()
        assertEquals(listOf<Block>(Block.Checklist(mutableListOf(CheckItem("أ", false), CheckItem("ب", false)))), b)
        type("\n")      // new empty item
        type("\n")      // Enter on the empty item leaves the list
        b = saved()
        assertEquals("dump=" + s.text.toString().replace("\n", "|") + " sel=" + s.selectionStart + " " + b, 2, ((b[0] as? Block.Checklist)?.items?.size ?: -1))
        assertTrue(b.size == 1 || (b.size == 2 && b[1] is Block.Text))
    }

    @Test
    fun backspaceAtListItemStartLeavesListKeepingText() {
        load(Block.Checklist(mutableListOf(CheckItem("نص", false)), Block.Checklist.KIND_BULLET))
        s.setSelection(0)
        ic.deleteSurroundingText(1, 0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("dump=" + s.text.toString().replace("\n", "|") + " sel=" + s.selectionStart,listOf<Block>(Block.Text("نص")), saved())
    }

    @Test
    fun numberPrefixTypedMakesNumberedList() {
        load(Block.Text(""))
        type("1")
        type(".")
        type(" ")
        type("بند")
        val b = saved()
        assertTrue(b[0] is Block.Checklist)
        assertEquals(Block.Checklist.KIND_NUMBER, (b[0] as Block.Checklist).kind)
        assertEquals("بند", (b[0] as Block.Checklist).items[0].text)
    }

    @Test
    fun selectAllCoversWholeNoteAcrossBlocks() {
        load(Block.Text("عنوان", heading = 1), Block.Image("x.jpg"),
            Block.Checklist(mutableListOf(CheckItem("أ", false))), Block.Audio("a.m4a", 1000))
        s.selectAll()
        assertEquals(0, s.selectionStart)
        assertEquals(s.text!!.length, s.selectionEnd)
    }

    @Test
    fun savedFormatSurvivesJsonRoundTrip() {
        load(Block.Text("عنوان", heading = 2), Block.Checklist(mutableListOf(CheckItem("أ", true)), Block.Checklist.KIND_CHECK),
            Block.Image("x.jpg", drawing = true), Block.Audio("a.m4a", 2500), Block.Text("خاتمة"))
        val b = saved()
        assertEquals(b, Note.parseBlocks(act.note.blocksJson()))
        assertEquals(5, b.size)
    }

    @Test
    fun undoRestoresPreviousContent() {
        load(Block.Text(""))
        type("أول")
        act.snapshotNow()
        type(" ثان")
        act.findViewById<android.widget.ImageButton>(R.id.btnUndo).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf<Block>(Block.Text("أول")), saved())
        act.findViewById<android.widget.ImageButton>(R.id.btnRedo).performClick()
        assertEquals(listOf<Block>(Block.Text("أول ثان")), saved())
    }

    @Test fun redrawSpanKeepsSpanAndRange() {
        load(Block.Audio("t_clip.m4a", 10_000), Block.Text("after"))
        val v = s
        val t = v.text!!
        val sp = t.getSpans(0, t.length, AudioAttachSpan::class.java)[0]
        val s0 = t.getSpanStart(sp); val e0 = t.getSpanEnd(sp); val f0 = t.getSpanFlags(sp)
        val before = t.toString()
        v.redrawAttachments("t_clip.m4a")
        assertEquals(before, t.toString())
        assertEquals(s0, t.getSpanStart(sp)); assertEquals(e0, t.getSpanEnd(sp)); assertEquals(f0, t.getSpanFlags(sp))
        assertEquals(1, t.getSpans(0, t.length, AudioAttachSpan::class.java).size)
    }
}
