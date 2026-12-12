package com.temzit.notes

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import androidx.core.content.ContextCompat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Pictures of the editor's top bar spacing and of the note menu with its new
 *  icons (run with -Pshots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class EditorChromeShotTest {

    @Test
    fun topBarAndMenu() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val db = Db.get(TestKit.app)
        val n = Note()
        n.title = "قائمة التسوق"
        n.blocks.add(Block.Text("حليب وخبز وبيض وحاجات أخرى للبيت"))
        db.insertNote(n)
        val a = Robolectric.buildActivity(SurfaceEditorActivity::class.java,
            Intent(TestKit.app, SurfaceEditorActivity::class.java).putExtra("note_id", n.id))
            .create().start().resume().visible().get()
        TestKit.settle(700)

        val dm = a.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val v = a.window.decorView
        v.layoutDirection = a.resources.configuration.layoutDirection
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val base = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(base))
        val dir = File("build/shots").also { it.mkdirs() }

        // the top bar alone
        val barH = (58 * dm.density).toInt().coerceAtMost(h)
        val bar = Bitmap.createBitmap(w, barH, Bitmap.Config.ARGB_8888)
        Canvas(bar).drawBitmap(base, Rect(0, 0, w, barH), Rect(0, 0, w, barH), null)
        File(dir, "editor-topbar.png").outputStream().use { bar.compress(Bitmap.CompressFormat.PNG, 92, it) }

        // the same screen with the note menu open, placed like the real popup
        val col = a.buildPopupContent(a.overflowItems()) {}
        col.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val pw = col.measuredWidth
        val ph = col.measuredHeight
        col.layout(0, 0, pw, ph)
        val anchor = a.findViewById<View>(R.id.btnMore)
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val margin = (8 * dm.density).toInt()
        val x = (loc[0] + anchor.width / 2 - pw / 2)
            .coerceIn(margin, (w - pw - margin).coerceAtLeast(margin))
        val y = loc[1] + anchor.height + margin
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(base, 0f, 0f, null)
        ContextCompat.getDrawable(a, R.drawable.popup_bg)?.let { bg ->
            bg.setBounds(x, y, x + pw, y + ph)
            bg.draw(c)
        }
        c.save()
        c.translate(x.toFloat(), y.toFloat())
        col.draw(c)
        c.restore()
        File(dir, "editor-menu.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 92, it) }
    }

    /** The multi-select bar with its new pin action. */
    @Test
    fun selectionBar() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        val m = Robolectric.buildActivity(MainActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(900)
        val dm = m.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val v = m.window.decorView
        v.layoutDirection = m.resources.configuration.layoutDirection
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val rv = m.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recycler)
        val card = rv.getChildAt(0) ?: rv.findViewHolderForAdapterPosition(0)?.itemView
        card?.performLongClick()
        TestKit.settle(400)
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(full))
        // just the bar: the last 90dp of the screen
        val barH = (90 * dm.density).toInt().coerceAtMost(h)
        val bar = Bitmap.createBitmap(w, barH, Bitmap.Config.ARGB_8888)
        Canvas(bar).drawBitmap(full, Rect(0, h - barH, w, h), Rect(0, 0, w, barH), null)
        val dir = File("build/shots").also { it.mkdirs() }
        File(dir, "selection-bar.png").outputStream().use { bar.compress(Bitmap.CompressFormat.PNG, 92, it) }
    }
}
