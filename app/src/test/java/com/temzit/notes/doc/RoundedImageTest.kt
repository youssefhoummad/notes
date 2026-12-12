package com.temzit.notes.doc

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.temzit.notes.Block
import com.temzit.notes.Lang
import com.temzit.notes.TestKit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** His request: images show with rounded corners. Renders an image block and
 *  inspects the actual pixels of its four corners. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class RoundedImageTest {

    private val photo = 0xFF2266CC.toInt()
    private val white = Color.WHITE

    private fun render(): Bitmap {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val app = TestKit.app
        val v = SingleSurfaceEditText(app)
        v.bindRender(0)
        val dm = app.resources.displayMetrics
        val w = dm.widthPixels
        DocRender.contentWidthPx = w - 2 * (16 * dm.density).toInt()
        v.setPadding((16 * dm.density).toInt(), (8 * dm.density).toInt(), (16 * dm.density).toInt(), 0)
        val bmp = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(photo)
        DocRender.putBitmap("img/rounded.png", bmp)
        v.setBlocks(listOf(Block.Image("img/rounded.png")))
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = v.measuredHeight.coerceAtLeast(1)
        v.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(white)
        v.draw(c)
        return out
    }

    @Test
    fun cornersAreCutAndEdgesStayFilled() {
        val img = render()
        // the drawn image box: the extent of pixels in the photo colour
        var x0 = img.width; var x1 = -1; var y0 = img.height; var y1 = -1
        for (y in 0 until img.height) for (x in 0 until img.width) {
            if (img.getPixel(x, y) == photo) {
                if (x < x0) x0 = x; if (x > x1) x1 = x
                if (y < y0) y0 = y; if (y > y1) y1 = y
            }
        }
        assertTrue("image not drawn", x1 > x0 && y1 > y0)
        val radius = DocRender.imageRadiusPx
        assertTrue("no radius configured", radius > 4)
        // the four corners are cut away (background shows through)
        assertTrue("corner", img.getPixel(x0 + 1, y0 + 1) != photo)
        assertTrue("corner", img.getPixel(x1 - 1, y0 + 1) != photo)
        assertTrue("corner", img.getPixel(x0 + 1, y1 - 1) != photo)
        assertTrue("corner", img.getPixel(x1 - 1, y1 - 1) != photo)
        // ... but the middle of every edge is still filled, and so is the centre
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        assertEquals(photo, img.getPixel(cx, y0 + 1))
        assertEquals(photo, img.getPixel(cx, y1 - 1))
        assertEquals(photo, img.getPixel(x0 + 1, cy))
        assertEquals(photo, img.getPixel(x1 - 1, cy))
        assertEquals(photo, img.getPixel(cx, cy))
        // the cut reaches about the configured radius along the top edge
        assertTrue("cut reaches the radius", img.getPixel(x0 + radius / 2, y0 + 1) != photo)
        assertEquals(photo, img.getPixel(x0 + radius + radius / 2, y0 + 1))
    }
}
