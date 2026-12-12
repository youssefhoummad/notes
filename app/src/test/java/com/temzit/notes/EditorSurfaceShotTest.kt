package com.temzit.notes

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Whole-screen renders of the two editor surfaces for the report: a note with
 *  several lines and a picture, and a task note with its format bar. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EditorSurfaceShotTest {

    private fun photo(): String {
        val name = "shot-photo.png"
        val f = MediaFiles.file(TestKit.app, name)
        if (!f.exists()) {
            val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
            Canvas(b).apply {
                drawColor(0xFF7BA7BC.toInt())
                drawCircle(280f, 300f, 170f, Paint().apply { color = 0xFFF2C14E.toInt() })
                drawCircle(650f, 230f, 110f, Paint().apply { color = 0xFFE07A5F.toInt() })
            }
            f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 92, it) }
        }
        return name
    }

    private fun open(n: Note): SurfaceEditorActivity {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        Db.get(TestKit.app).insertNote(n)
        val a = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(TestKit.app, SurfaceEditorActivity::class.java).putExtra("note_id", n.id))
            .create().start().resume().visible().get()
        TestKit.settle(900)
        return a
    }

    private fun snap(a: android.app.Activity, name: String) {
        val dm = a.resources.displayMetrics
        val v = a.window.decorView
        v.layoutDirection = a.resources.configuration.layoutDirection
        v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, dm.widthPixels, dm.heightPixels)
        val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 92, it) }
    }

    @Test
    fun noteWithTextAndPicture() {
        val n = Note()
        n.title = "ملاحظة بالصور"
        n.blocks.add(Block.Text("سطر أول من الملاحظة"))
        n.blocks.add(Block.Text("سطر ثانٍ يليه نص عادي يمتد قليلاً على السطر"))
        n.blocks.add(Block.Image(photo()))
        n.blocks.add(Block.Text("سطر بعد الصورة"))
        snap(open(n), "editor-note.png")
    }

    @Test
    fun taskNoteWithFormatBar() {
        val n = Note()
        n.title = "قائمة المهام"
        n.type = Note.TYPE_TASK
        n.blocks.add(Block.Checklist(mutableListOf(
            CheckItem("حليب", false), CheckItem("خبز", false), CheckItem("بيض", false)),
            Block.Checklist.KIND_CHECK))
        n.blocks.add(Block.Text("ملاحظة أسفل القائمة"))
        snap(open(n), "editor-task.png")
    }
}
