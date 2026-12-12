package com.temzit.notes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import com.temzit.notes.doc.DocRender
import com.temzit.notes.doc.SingleSurfaceEditText
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the three requested features to build/shots for visual inspection
 *  (run with -Pshots). */
private val shotDir = File("build/shots").also { it.mkdirs() }

private fun save(b: Bitmap, name: String) {
    File(shotDir, name).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 92, it) }
}

private fun setWeight(w: Int) {
    TestKit.app.getSharedPreferences("settings", Context.MODE_PRIVATE)
        .edit().putInt("fontweight", w).commit()
}

private fun snapActivity(a: Activity, name: String) {
    TestKit.settle(700)
    val dm = a.resources.displayMetrics
    val v = a.window.decorView
    v.layoutDirection = a.resources.configuration.layoutDirection
    v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
    v.layout(0, 0, dm.widthPixels, dm.heightPixels)
    val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
    v.draw(Canvas(b))
    save(b, name)
}

/** One note body line at the chosen weight. */
private fun line(weight: Int, text: String): Bitmap {
    setWeight(weight)
    val app = TestKit.app
    val v = SingleSurfaceEditText(app)
    v.bindRender(0)
    val dm = app.resources.displayMetrics
    val w = dm.widthPixels - 2 * (16 * dm.density).toInt()
    DocRender.contentWidthPx = w
    v.setPadding(0, (6 * dm.density).toInt(), 0, 0)
    v.setBlocks(listOf(Block.Text(text)))
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    val h = v.measuredHeight.coerceAtLeast(1)
    v.layout(0, 0, w, h)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    c.drawColor(Color.WHITE)
    v.draw(c)
    return out
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WeightShotTest {
    @Test
    fun specimen() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val arText = "هذا نص تجريبي لقياس سمك الخط في الملاحظات"
        val enText = "The quick brown fox jumps over the lazy dog 123"
        val ar = listOf(200, 300, 400, 500, 600).map { it to line(it, arText) }
        val en = listOf(200, 300, 400, 500, 600).map { it to line(it, enText) }
        val gutter = 130
        val gap = 60
        val w = (ar + en).maxOf { it.second.width } + gutter
        val h = (ar + en).sumOf { it.second.height } + gap + 40
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF777777.toInt(); textSize = 34f
        }
        var y = 20
        for ((weight, bmp) in ar) {
            c.drawText(weight.toString(), 20f, y + bmp.height * 0.65f, label)
            c.drawBitmap(bmp, (gutter - 40).toFloat(), y.toFloat(), null)
            y += bmp.height
        }
        y += gap
        for ((weight, bmp) in en) {
            c.drawText(weight.toString(), 20f, y + bmp.height * 0.65f, label)
            c.drawBitmap(bmp, (gutter - 40).toFloat(), y.toFloat(), null)
            y += bmp.height
        }
        save(out, "weight-200-600.png")
        // what each step actually produced, per script, for the record
        fun inkOf(b: Bitmap): Int {
            var n = 0
            for (y2 in 0 until b.height) for (x2 in 0 until b.width) {
                val p = b.getPixel(x2, y2)
                if ((Color.red(p) + Color.green(p) + Color.blue(p)) / 3 < 235) n++
            }
            return n
        }
        val report = StringBuilder()
        ar.forEach { (wt, b) -> report.append("ar ").append(wt).append(": ").append(inkOf(b)).append('\n') }
        en.forEach { (wt, b) -> report.append("en ").append(wt).append(": ").append(inkOf(b)).append('\n') }
        File(shotDir, "weight-ink.txt").writeText(report.toString())
    }

    @Test
    fun settingsRow() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        setWeight(600)
        val s = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible().get()
        snapActivity(s, "weight-settings.png")
        // the chips sit below the fold: a second shot with the weight row in view
        val row = s.findViewById<View>(R.id.weightRow)
        var p: android.view.ViewParent? = row.parent
        while (p != null && p !is androidx.core.widget.NestedScrollView) p = p.parent
        (p as? androidx.core.widget.NestedScrollView)?.scrollTo(0, (row.top - 40).coerceAtLeast(0))
        snapActivity(s, "weight-chips.png")
    }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PinShotTest {
    @Test
    fun pinnedNoteOnTop() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        fun add(title: String, body: String, updated: Long): Note {
            val n = Note(); n.title = title; n.blocks.add(Block.Text(body)); n.updated = updated
            db.insertNote(n); return n
        }
        val pinned = add("ملاحظة مثبتة", "هذه الملاحظة مثبتة فتبقى في أعلى القائمة.", 1000)
        add("قائمة التسوق", "حليب، خبز، بيض", 5000)
        add("أفكار", "فكرة أولى وفكرة ثانية", 4000)
        pinned.pinned = true
        db.updateNote(pinned)
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        snapActivity(m, "pin-main.png")
    }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class PinEnShotTest {
    /** The English interface: the pin mark sits on the opposite corner. */
    @Test
    fun pinnedNoteOnTopEnglish() {
        TestKit.reset(Lang.EN, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        fun add(title: String, body: String, updated: Long): Note {
            val n = Note(); n.title = title; n.blocks.add(Block.Text(body)); n.updated = updated
            db.insertNote(n); return n
        }
        val pinned = add("Pinned note", "This note is pinned so it stays at the top of the list.", 1000)
        add("Shopping list", "Milk, bread, eggs", 5000)
        add("Ideas", "First idea and a second one", 4000)
        pinned.pinned = true
        db.updateNote(pinned)
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        snapActivity(m, "pin-main-en.png")
    }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RoundedImageShotTest {
    @Test
    fun roundedImageInNote() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        val photo = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply {
            drawColor(0xFF7BA7BC.toInt())
            drawCircle(300f, 300f, 170f, Paint().apply { color = 0xFFF2C14E.toInt() })
            drawCircle(650f, 220f, 110f, Paint().apply { color = 0xFFE07A5F.toInt() })
        }
        DocRender.putBitmap("img/rounded-shot.jpg", photo)
        v.setBlocks(listOf(
            Block.Text("صورة داخل الملاحظة", heading = 2),
            Block.Image("img/rounded-shot.jpg"),
            Block.Text("الصورة بزوايا مستديرة")))
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        save(out, "rounded-image.png")
    }
}
