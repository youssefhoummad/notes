package com.temzit.notes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The two display modes side by side for the report (run with -Pshots). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ViewModeShotTest {

    /** Pretend the phone has a gesture bar, so the render shows what the bar
     *  and the content do underneath it. */
    private fun gestureBar(a: Activity) {
        val insets = androidx.core.view.WindowInsetsCompat.Builder()
            .setInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars(),
                androidx.core.graphics.Insets.of(0, 0, 0, 48))
            .build()
        androidx.core.view.ViewCompat.dispatchApplyWindowInsets(a.window.decorView, insets)
    }

    private fun snap(a: Activity, name: String) {
        gestureBar(a)
        TestKit.settle(800)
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
        // the bottom edge on its own: what shows behind and below the floating bar
        val cropH = 380.coerceAtMost(dm.heightPixels)
        val crop = Bitmap.createBitmap(b, 0, dm.heightPixels - cropH, dm.widthPixels, cropH)
        File(dir, "bottom-$name").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 92, it) }
    }

    private fun open(): MainActivity =
        Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible().get()

    @Test
    fun grid() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        repeat(4) { i ->
            val n = Note(); n.title = "ملاحظة إضافية ${i + 1}"
            n.blocks.add(Block.Text("نص إضافي لملء الشاشة حتى الحافة السفلية."))
            Db.get(TestKit.app).insertNote(n)
        }
        ViewMode.set(TestKit.app, ViewMode.GRID)
        snap(open(), "notes-grid.png")
    }

    @Test
    fun tasksBottomEdge() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        val a = open()
        a.findViewById<View>(R.id.tabTasks).performClick()
        snap(a, "tasks-bottom.png")
    }

    @Test
    fun list() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        TestKit.seed()
        // a real category chip, so the row shows what his picture shows: الكل,
        // a category, غير مصنف
        Db.get(TestKit.app).addCategory("أفكار")
        // enough notes that a card is cut by the bottom of the screen, so the
        // render shows content running under the bar to the very edge
        repeat(4) { i ->
            val n = Note(); n.title = "ملاحظة إضافية ${i + 1}"
            n.blocks.add(Block.Text("نص إضافي لملء الشاشة حتى الحافة السفلية."))
            Db.get(TestKit.app).insertNote(n)
        }
        ViewMode.set(TestKit.app, ViewMode.LIST)
        snap(open(), "notes-list.png")
    }
}
