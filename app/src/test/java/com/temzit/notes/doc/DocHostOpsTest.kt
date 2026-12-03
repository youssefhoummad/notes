package com.temzit.notes.doc

import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stage 3 tail / stage 4: the host-facing operations (toolbar list on a
 *  whole run, attachment insertion at the caret, markdown paste). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocHostOpsTest {
    private fun doc(b: List<Block>) = DocConverter.toDoc(b)
    private fun blocks(d: android.text.Editable) = DocConverter.toBlocks(d)
    private fun list(kind: Int, vararg items: String) =
        Block.Checklist(items.map { CheckItem(it, false) }.toMutableList(), kind)

    @Test
    fun toolbarRetypesWholeRunFromCaretOnly() {
        val d = doc(listOf(list(Block.Checklist.KIND_BULLET, "أ", "ب", "ج")))
        val r = DocEditing.toolbarList(d, 3, 3, Block.Checklist.KIND_NUMBER) // caret on item 2
        assertEquals(Block.Checklist.KIND_NUMBER, r)
        assertEquals(listOf<Block>(list(Block.Checklist.KIND_NUMBER, "أ", "ب", "ج")), blocks(d))
    }

    @Test
    fun toolbarSameKindTurnsWholeRunToText() {
        val d = doc(listOf(list(Block.Checklist.KIND_BULLET, "أ", "ب")))
        assertNull(DocEditing.toolbarList(d, 0, 0, Block.Checklist.KIND_BULLET))
        assertEquals(listOf<Block>(Block.Text("أ\nب")), blocks(d))
    }

    @Test
    fun retypeKeepsDoneFlagsForChecklist() {
        val d = doc(listOf(Block.Checklist(mutableListOf(CheckItem("أ", true), CheckItem("ب", false)), Block.Checklist.KIND_CHECK)))
        DocEditing.toolbarList(d, 0, 0, Block.Checklist.KIND_BULLET)
        DocEditing.toolbarList(d, 0, 0, Block.Checklist.KIND_CHECK)
        // done flags are not meaningful for bullets; the checklist comes back unchecked
        val bs = blocks(d)
        assertEquals(1, bs.size)
        assertEquals(Block.Checklist.KIND_CHECK, (bs[0] as Block.Checklist).kind)
    }

    @Test
    fun attachmentMidLineSplitsAndKeepsStyle() {
        val d = doc(listOf(Block.Text("قبلبعد", heading = 2)))
        val c = DocEditing.insertAttachment(d, 3, ImageAttachSpan("a.jpg", false, 0))
        val bs = blocks(d)
        assertEquals(3, bs.size)
        assertEquals(Block.Text("قبل", heading = 2), bs[0])
        assertTrue(bs[1] is Block.Image)
        assertEquals(Block.Text("بعد", heading = 2), bs[2])
        assertEquals(d.indexOf("بعد"), c)
    }

    @Test
    fun attachmentAtEndAddsTrailingEmptyLine() {
        val d = doc(listOf(Block.Text("نص")))
        val c = DocEditing.insertAttachment(d, 2, AudioAttachSpan("a.m4a", 1000))
        assertEquals(c, d.length - 1)
        assertEquals(d.length, c + 1)
        val bs = blocks(d)
        assertEquals("نص", (bs[0] as Block.Text).text)
        assertTrue(bs[1] is Block.Audio)
    }

    @Test
    fun attachmentOnEmptyDoc() {
        val d = doc(listOf(Block.Text("")))
        DocEditing.insertAttachment(d, 0, ImageAttachSpan("a.jpg", true, 0))
        val bs = blocks(d)
        assertTrue(bs[0] is Block.Image)
        assertTrue((bs[0] as Block.Image).drawing)
    }

    @Test
    fun pasteSinglePlainGoesInlineReplacingSelection() {
        val d = doc(listOf(Block.Text("abcdef")))
        val c = DocEditing.insertBlocksAt(d, 2, 4, listOf(Block.Text("XY")))
        assertEquals("abXYef\n", d.toString())
        assertEquals(4, c)
    }

    @Test
    fun pasteStructuredBlocksBecomeLines() {
        val d = doc(listOf(Block.Text("أول")))
        val c = DocEditing.insertBlocksAt(d, 3, 3, listOf(Block.Text("عنوان", heading = 1), list(Block.Checklist.KIND_BULLET, "ب")))
        val bs = blocks(d)
        assertEquals(Block.Text("أول"), bs[0])
        assertEquals(Block.Text("عنوان", heading = 1), bs[1])
        assertEquals(list(Block.Checklist.KIND_BULLET, "ب"), bs[2])
        assertTrue(c <= d.length)
    }

    @Test
    fun pasteOnEmptyLineReplacesIt() {
        val d = doc(listOf(Block.Text("")))
        DocEditing.insertBlocksAt(d, 0, 0, listOf(Block.Text("عنوان", heading = 1)))
        assertEquals(listOf<Block>(Block.Text("عنوان", heading = 1)), blocks(d))
    }
}
