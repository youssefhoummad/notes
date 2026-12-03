package com.temzit.notes

import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** "نسخ الملاحظة": the whole note as one plain-text string for the clipboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CopyNoteTest {

    private lateinit var act: SurfaceEditorActivity

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("notes3.db")
        val ctrl = Robolectric.buildActivity(SurfaceEditorActivity::class.java, Intent(ctx, SurfaceEditorActivity::class.java)).setup()
        act = ctrl.get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (try { act.note; true } catch (_: UninitializedPropertyAccessException) { false }) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun plainTextCoversTitleParagraphsAndChecklistItems() {
        act.note.title = "خطة الأسبوع"
        act.findViewById<com.temzit.notes.doc.SingleSurfaceEditText>(R.id.surface).setBlocks(listOf(
            Block.Text("الفقرة الأولى"),
            Block.Checklist(mutableListOf(CheckItem("المهمة واحد", false), CheckItem("", false))),
            Block.Text("")))
        val txt = act.notePlainText()
        assertTrue(txt.contains("خطة الأسبوع"))
        assertTrue(txt.contains("الفقرة الأولى"))
        assertTrue(txt.contains("المهمة واحد"))
    }

    @Test fun emptyBlocksAndBlankItemsAreSkipped() {
        act.note.title = ""
        act.findViewById<com.temzit.notes.doc.SingleSurfaceEditText>(R.id.surface).setBlocks(listOf(
            Block.Text(""),
            Block.Checklist(mutableListOf(CheckItem("", false))),
            Block.Text("النص الوحيد")))
        assertEquals("النص الوحيد", act.notePlainText())
    }
}
