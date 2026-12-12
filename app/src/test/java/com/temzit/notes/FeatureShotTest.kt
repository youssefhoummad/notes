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
private fun line(weight: Int): Bitmap {
    setWeight(weight)
    val app = TestKit.app
    val v = SingleSurfaceEditText(app)
    v.bindRender(0)
    val dm = app.resources.displayMetrics
    val w = dm.widthPixels - 2 * (16 * dm.density).toInt()
    DocRender.contentWidthPx = w
    v.setPadding(0, (6 * dm.density).toInt(), 0, 0)
    v.setBlocks(listOf(Block.Text("هذا نص تجريبي لقياس سمك الخط في الملاحظات")))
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
        val rows = listOf(300, 400, 500, 600).map { it to line(it) }
        val gutter = 130
        val w = rows.maxOf { it.second.width } + gutter
        val h = rows.sumOf { it.second.height } + 40
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF777777.toInt(); textSize = 34f
        }
        var y = 20
        for ((weight, bmp) in rows) {
            c.drawText(weight.toString(), 20f, y + bmp.height * 0.65f, label)
            c.drawBitmap(bmp, (gutter - 40).toFloat(), y.toFloat(), null)
            y += bmp.height
        }
        save(out, "weight-300-600.png")
        // what each step actually produced, for the record
        val ink = rows.joinToString("\n") { (w, b) ->
            var n = 0
            for (y in 0 until b.height) for (x in 0 until b.width) {
                val p = b.getPixel(x, y)
                if ((Color.red(p) + Color.green(p) + Color.blue(p)) / 3 < 235) n++
            }
            "$w: $n"
        }
        File(shotDir, "weight-ink.txt").writeText(ink + "\n")
    }

    @Test
    fun settingsRow() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        setWeight(600)
        val s = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible().get()
        snapActivity(s, "weight-settings.png")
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
