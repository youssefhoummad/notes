package com.temzit.notes

import android.content.Intent
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Update path: notes saved by the previous public release (v72, block format
 * stored in the same database) are opened and saved by the single editor.
 * The stored blocks must come back identical. Db, Models, NoteSaver and the
 * media folders are byte-for-byte unchanged since v72.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdatePathTest {

    private fun fixture(): MutableList<Block> = mutableListOf(
        Block.Text("عنوان كبير", heading = 1),
        Block.Text("فقرة عادية مع نص غامق ومائل وتحته خط", spans = mutableListOf(
            StyleRange(10, 14, InlineStyles.BOLD), StyleRange(18, 22, InlineStyles.ITALIC),
            StyleRange(23, 27, InlineStyles.UNDERLINE), StyleRange(28, 34, InlineStyles.STRIKE))),
        Block.Text("سطر ثان بعده مباشرة"),
        Block.Text("اقتباس من سطر واحد", quote = true),
        Block.Text("Bold paragraph", bold = true),
        Block.Text("Italic paragraph", italic = true),
        Block.Text("Struck paragraph", strike = true),
        Block.Text("عنوان ثان", heading = 2),
        Block.Text("عنوان ثالث", heading = 3),
        Block.Checklist(mutableListOf(CheckItem("مهمة منجزة", true), CheckItem("مهمة جديدة", false)), Block.Checklist.KIND_CHECK),
        Block.Text("بين قائمتين"),
        Block.Checklist(mutableListOf(CheckItem("نقطة واحدة", false), CheckItem("نقطة ثانية", false)), Block.Checklist.KIND_BULLET),
        Block.Text("فقرة"),
        Block.Checklist(mutableListOf(CheckItem("الأول", false), CheckItem("الثاني", false), CheckItem("الثالث", false)), Block.Checklist.KIND_NUMBER),
        Block.Image("img_1.jpg", false, 70),
        Block.Image("draw_1.png", true, 100),
        Block.Audio("rec_1.m4a", 65000),
        Block.Text("خاتمة English mixed 123"))

    private lateinit var ctrl: org.robolectric.android.controller.ActivityController<SurfaceEditorActivity>


    /** Content and styles line by line, independent of how paragraphs are grouped in blocks
     *  (the single editor merges neighbouring same-style paragraphs into one block). */
    private fun canon(blocks: List<Block>): List<String> {
        val out = mutableListOf<String>()
        for (b in blocks) when (b) {
            is Block.Text -> {
                var off = 0
                for (line in b.text.split("\n")) {
                    val sp = b.spans.filter { it.start >= off && it.end <= off + line.length }
                        .map { "${it.kind}${it.start - off}-${it.end - off}" }.sorted()
                    out += "T|$line|h${b.heading}|b${b.bold}|i${b.italic}|s${b.strike}|q${b.quote}|$sp"
                    off += line.length + 1
                }
            }
            is Block.Checklist -> b.items.forEach { out += "C${b.kind}|${it.text}|${it.done}" }
            is Block.Image -> out += "I|${b.path}|${b.drawing}|${b.size}"
            is Block.Audio -> out += "A|${b.path}|${b.durationMs}"
        }
        return out
    }

    private fun open(id: Long): SurfaceEditorActivity {
        val ctx = TestKit.app
        ctrl = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(ctx, SurfaceEditorActivity::class.java).putExtra("note_id", id)).setup()
        val act = ctrl.get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (act.findViewById<android.widget.TextView>(R.id.metaDate).text.isNotEmpty()) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
        return act
    }

    @Test fun v72NoteSurvivesOpenAndSaveUntouched() {
        TestKit.reset()
        val db = Db.get(TestKit.app)
        val n = Note(); n.title = "عنوان الملاحظة"; n.theme = 3; n.categoryId = 0
        n.created = 1111L; n.updated = 2222L
        n.blocks = fixture()
        val id = db.insertNote(n)
        val before = db.noteById(id)!!
        val beforeJson = before.blocksJson()

        val act = open(id)
        act.syncNote()
        assertEquals("content after opening", canon(before.blocks), canon(act.note.blocks))

        ctrl.pause()                 // the editor saves on pause, like leaving the note
        TestKit.settle(800)
        val after = Db.get(TestKit.app).noteById(id)!!
        assertEquals("stored content after saving", canon(before.blocks), canon(after.blocks))
        // a second open and save changes nothing more
        val act2 = open(id)
        ctrl.pause(); TestKit.settle(800)
        assertEquals(after.blocksJson(), Db.get(TestKit.app).noteById(id)!!.blocksJson())
        assertEquals(before.title, after.title)
        assertEquals(before.theme, after.theme)
        assertEquals(before.type, after.type)
        assertEquals(before.categoryId, after.categoryId)
        assertEquals(before.created, after.created)
    }

    @Test fun checklistTaskNoteSurvives() {
        TestKit.reset()
        val db = Db.get(TestKit.app)
        val n = Note(); n.title = "قائمة"; n.type = Note.TYPE_TASK
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("حليب", true), CheckItem("خبز", false)), Block.Checklist.KIND_CHECK))
        val id = db.insertNote(n)
        val before = db.noteById(id)!!.blocksJson()
        val act = open(id)
        ctrl.pause(); TestKit.settle(800)
        val after = Db.get(TestKit.app).noteById(id)!!
        assertEquals(before, after.blocksJson())
        assertEquals(Note.TYPE_TASK, after.type)
    }
}
