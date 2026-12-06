package com.temzit.notes

import android.content.Intent
import android.view.inputmethod.EditorInfo
import com.temzit.notes.doc.ListSpan
import com.temzit.notes.doc.SingleSurfaceEditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real create-new-task path (MainActivity.createNote in tasks mode seeds a
 *  checklist with one empty item, inserts it, opens the editor with is_new).
 *  The page must open WITH a checkbox, and Enter on a typed item must put a
 *  checkbox on the new line. No device or emulator involved. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewTaskTest {

    private fun openNewTask(): Pair<SurfaceEditorActivity, SingleSurfaceEditText> {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val ctx = TestKit.app
        // exactly what MainActivity.createNote does when modeTasks is on
        val n = Note()
        n.type = Note.TYPE_TASK
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("", false))))
        val id = Db.get(ctx).insertNote(n)
        val act = Robolectric.buildActivity(
            SurfaceEditorActivity::class.java,
            Intent(ctx, SurfaceEditorActivity::class.java)
                .putExtra("note_id", id).putExtra("is_new", true)
        ).setup().get()
        TestKit.settle(1200)
        return act to act.findViewById(R.id.surface)
    }

    @Test
    fun newTaskOpensWithCheckbox() {
        val (_, s) = openNewTask()
        val t = s.text!!
        val spans = t.getSpans(0, t.length, ListSpan::class.java)
        assertEquals("dump=" + t.toString().replace("\n", "|"), 1, spans.size)
        assertEquals(Block.Checklist.KIND_CHECK, spans[0].kind)
    }

    @Test
    fun enterOnTypedItemPutsCheckboxOnNewLine() {
        val (_, s) = openNewTask()
        s.requestFocus()
        s.setSelection(0)
        val ic = s.onCreateInputConnection(EditorInfo())!!
        ic.commitText("حليب", 1); shadowOf(android.os.Looper.getMainLooper()).idle()
        ic.commitText("\n", 1); shadowOf(android.os.Looper.getMainLooper()).idle()
        val t = s.text!!
        val spans = t.getSpans(0, t.length, ListSpan::class.java)
        assertEquals("dump=" + t.toString().replace("\n", "|"), 2, spans.size)
        assertTrue(spans.all { it.kind == Block.Checklist.KIND_CHECK })
        // the cursor sits on the new (second) item line
        assertTrue("sel=" + s.selectionStart, s.selectionStart > 0)
    }
}
