package com.temzit.notes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.temzit.notes.doc.DocRender
import com.temzit.notes.doc.SingleSurfaceEditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Text weight setting (his request: 400, 500, 600). Checks the setting
 *  round-trips and that every step really renders heavier than the one below
 *  it - measured on real pixels, not on the typeface object. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class FontWeightTest {

    private fun setWeight(w: Int) {
        TestKit.app.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .edit().putInt("fontweight", w).commit()
    }

    @Test
    fun defaultWeightIs400() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        assertEquals(400, FontScale.weight(TestKit.app))
        assertEquals(0f, FontScale.weightStrokePx(TestKit.app), 0.0001f)
    }

    @Test
    fun everyWeightRoundTrips() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        for (w in FontScale.WEIGHTS) {
            setWeight(w)
            assertEquals(w, FontScale.weight(TestKit.app))
        }
        // a stored value that is not one of the choices falls back to 400
        setWeight(750)
        assertEquals(400, FontScale.weight(TestKit.app))
    }

    @Test
    fun eachStepRendersHeavier() {
        val ink = listOf(200, 300, 400, 500, 600).map { drawnInk(it) }
        // 200 and 300 ask for lighter faces: they can never be heavier than 400
        assertTrue("200 vs 300: $ink", ink[0] <= ink[1])
        assertTrue("300 vs 400: $ink", ink[1] <= ink[2])
        assertTrue("400 vs 500: $ink", ink[2] < ink[3])
        assertTrue("500 vs 600: $ink", ink[3] < ink[4])
    }


    /** His rule: a weight the font cannot show is never offered. */
    @Test
    fun offeredWeightsAreExactlyTheOnesThatRenderDifferently() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val offered = FontScale.availableWeights(TestKit.app)
        assertTrue("400 is always offered", 400 in offered)
        val base = drawnInk(400)
        val prod = FontScale.WEIGHTS.associateWith { FontScale.inkOf(TestKit.app, it) }
        for (w in FontScale.WEIGHTS) {
            val ink = drawnInk(w)
            // 400 is the normal face and always offered, even though it is the
            // one everything else is measured against
            val differs = w == 400 || kotlin.math.abs(ink - base) > (base / 50).coerceAtLeast(8)
            assertEquals("weight $w offered=$offered ink=$ink base=$base detector=$prod", differs, w in offered)
        }
    }

    /** Dark pixels of the same Arabic line drawn at [weight]. */
    private fun drawnInk(weight: Int): Int {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        setWeight(weight)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        v.setBlocks(listOf(Block.Text("نص عربي لقياس سمك الخط في الملاحظات")))
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        v.draw(c)
        var n = 0
        for (y in 0 until h) for (x in 0 until w) {
            val p = out.getPixel(x, y)
            val lum = (Color.red(p) + Color.green(p) + Color.blue(p)) / 3
            if (lum < 235) n++
        }
        return n
    }
}
