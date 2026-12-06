package com.temzit.notes.doc

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.Lang
import com.temzit.notes.TestKit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Visual check of the single surface with an Arabic RTL note: renders the
 *  view to build/shots/surface-ar.png for human inspection (run with -Pshots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class SurfaceShotTest {

    @Test
    fun arabicRtlNote() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)

        // a real bitmap for the image span
        val bmp = Bitmap.createBitmap(600, 360, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply {
            drawColor(0xFF7BA7BC.toInt())
            drawCircle(300f, 180f, 110f, android.graphics.Paint().apply { color = 0xFFF2C14E.toInt() })
        }
        DocRender.putBitmap("img/shot.jpg", bmp)

        v.setBlocks(listOf(
            Block.Text("عنوان الملاحظة الرئيسي", heading = 1),
            Block.Text("هذا نص عادي باللغة العربية يمتد على أكثر من سطر واحد لكي نتأكد من أن الالتفاف يعمل بشكل صحيح من اليمين إلى اليسار."),
            Block.Text("English line for mixed direction"),
            Block.Text("اقتباس بشريط ملون على الجانب الأيمن", quote = true),
            Block.Checklist(mutableListOf(
                CheckItem("المهمة الأولى غير منجزة", false),
                CheckItem("مهمة منجزة يتوسطها خط", true),
                CheckItem("المهمة الثالثة", false)), Block.Checklist.KIND_CHECK),
            Block.Checklist(mutableListOf(
                CheckItem("نقطة أولى", false),
                CheckItem("نقطة ثانية", false)), Block.Checklist.KIND_BULLET),
            Block.Checklist(mutableListOf(
                CheckItem("العنصر المرقم الأول", false),
                CheckItem("العنصر المرقم الثاني", false)), Block.Checklist.KIND_NUMBER),
            Block.Image("img/shot.jpg", drawing = false, size = 0),
            Block.Audio("aud/shot.m4a", 83000L),
            Block.Text("سطر أخير بعد الوسائط")))

        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, "surface-ar.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** What a brand-new task page shows: one empty checklist item. The
     *  checkbox must be visible on the empty line. */
    @Test
    fun newTaskPage() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        v.setBlocks(listOf(
            Block.Checklist(mutableListOf(CheckItem("", false)), Block.Checklist.KIND_CHECK)))
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, "task-new-empty.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** After typing one item and pressing Enter: both lines carry a checkbox,
     *  the second one empty. */
    @Test
    fun newTaskAfterEnter() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        v.setBlocks(listOf(
            Block.Checklist(mutableListOf(
                CheckItem("حليب", false),
                CheckItem("", false)), Block.Checklist.KIND_CHECK)))
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, "task-after-enter.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** Task rule: checking an item sinks it to the bottom of the list.
     *  Renders before/after of checking the middle item of three. */
    @Test
    fun taskSinkChecked() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        v.moveCheckedToBottom = true
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        // layout + span changes touch TextView.checkForResize, which needs
        //  LayoutParams (a detached view has none)
        v.layoutParams = ViewGroup.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        v.setBlocks(listOf(
            Block.Checklist(mutableListOf(
                CheckItem("المهمة الأولى", false),
                CheckItem("مهمة ثانية", false),
                CheckItem("مهمة ثالثة", false)), Block.Checklist.KIND_CHECK)))
        val dir = File("build/shots").also { it.mkdirs() }
        fun render(name: String) {
            v.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val h = v.measuredHeight.coerceAtLeast(1)
            v.layout(0, 0, w, h)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(Color.WHITE)
            v.draw(c)
            File(dir, name).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
        render("task-sink-before.png")
        // check the middle item, then sink it (the tap path itself is covered
        //  by CheckedSinkTest; here we only need the render)
        val s = v.text!!.toString()
        val off = s.indexOf("ثانية")
        val ls = s.lastIndexOf('\n', off - 1).let { if (it < 0) 0 else it + 1 }
        val sp = v.text!!.getSpans(ls, ls + 1, ListSpan::class.java).first()
        sp.done = true
        v.edit { doc -> DocEditing.sinkCheckedLine(doc, ls); null }
        render("task-sink-after.png")
    }

    @Test
    fun multiLineQuote() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        v.setBlocks(listOf(
            Block.Text("نص قبل الاقتباس"),
            Block.Text("بعض النصوص مقصوصة (حدود... -\u00BB حدود وتظليل)", quote = true),
            Block.Text("ولكن الاقتباس متعدد الأسطر ولو بعده نص وهذا السطر طويل بما يكفي ليلتف على أكثر من سطر واحد داخل الاقتباس", quote = true),
            Block.Text("سطر قصير ثالث", quote = true),
            Block.Text("نص بعد الاقتباس"),
            Block.Text("اقتباس من سطر واحد", quote = true),
            Block.Text("نص أخير")))
        v.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, "quote-multi.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
}
