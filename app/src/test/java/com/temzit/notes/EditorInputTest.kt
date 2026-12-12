package com.temzit.notes

import android.content.Intent
import android.view.View
import com.temzit.notes.doc.DocRender
import com.temzit.notes.doc.ImageAttachSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The two things he reported on 1.83-test: the body must take more than one
 *  line, and a picture must land where he was typing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorInputTest {

    private fun openEditor(note: Note): SurfaceEditorActivity {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        Db.get(TestKit.app).insertNote(note)
        val a = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(TestKit.app, SurfaceEditorActivity::class.java).putExtra("note_id", note.id))
            .create().start().resume().visible().get()
        TestKit.settle(500)
        return a
    }

    @Test
    fun enterInTheBodyAddsAnotherLine() {
        val n = Note(); n.title = "ملاحظة"; n.blocks.add(Block.Text("سطر أول"))
        val a = openEditor(n)
        val surface = a.findViewById<com.temzit.notes.doc.SingleSurfaceEditText>(R.id.surface)
        val end = surface.text!!.indexOf("سطر أول") + "سطر أول".length
        surface.setSelection(end)
        surface.text!!.insert(end, "\nسطر ثانٍ")
        TestKit.settle(300)
        val text = surface.text!!.toString()
        assertTrue("two lines: $text", text.contains("سطر أول\nسطر ثانٍ"))
        val blocks = surface.toBlocks()
        assertTrue("kept as text", blocks.any { it is Block.Text && it.text.contains("سطر ثانٍ") })
    }

    @Test
    fun aPictureIsInsertedWhereTheCaretWasNotAtTheEnd() {
        val n = Note(); n.title = "ملاحظة"
        n.blocks.add(Block.Text("أول سطر"))
        n.blocks.add(Block.Text("سطر أخير"))
        val a = openEditor(n)
        val surface = a.findViewById<com.temzit.notes.doc.SingleSurfaceEditText>(R.id.surface)
        // the caret sits inside the first line, as if he had just been typing there
        surface.setSelection(2)
        surface.clearFocus() // the toolbar button takes the focus, as on a device
        a.attach(ImageAttachSpan("img/x.jpg", false, 0))
        TestKit.settle(400)
        val blocks = a.note.blocks
        val idx = blocks.indexOfFirst { it is Block.Image }
        assertTrue("picture inserted", idx >= 0)
        // it went near the caret (the first line was split there), not after
        // the last line of the note
        assertTrue("near the caret: idx=$idx of ${blocks.size}", idx in 0 until blocks.size - 1)
        assertTrue("before the last line", blocks.last() is Block.Text)
    }

    @Test
    fun aTaskNoteKeepsTheCaretInTheBodyAfterTheListEnds() {
        val n = Note(); n.title = "مهمة"; n.type = Note.TYPE_TASK
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("حليب", false), CheckItem("", false)),
            Block.Checklist.KIND_CHECK))
        val a = openEditor(n)
        val surface = a.findViewById<com.temzit.notes.doc.SingleSurfaceEditText>(R.id.surface)
        val title = a.findViewById<View>(R.id.editTitle)
        val s = surface.text!!.toString()
        val emptyItem = s.lastIndexOf('\n', s.length - 2) + 1
        surface.setSelection(emptyItem)
        surface.text!!.insert(emptyItem, "\n")
        TestKit.settle(400)
        assertFalse("the title did not take the focus", title.isFocused)
        assertTrue("the body kept it", surface.isFocused)
    }

    @Test
    fun aTaskNoteShowsTheFormatBar() {
        val n = Note(); n.title = "مهمة"; n.type = Note.TYPE_TASK
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("", false)), Block.Checklist.KIND_CHECK))
        val a = openEditor(n)
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.toolbar).visibility)
        // the picture button is there to tap
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.toolImage).visibility)
    }
}
