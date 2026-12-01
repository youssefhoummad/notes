package com.temzit.notes

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.ContextCompat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class CheckboxFillTest {
    private fun render(res: Int, state: IntArray? = null): Bitmap {
        val d = ContextCompat.getDrawable(TestKit.app, res)!!.mutate()
        if (state != null) d.state = state
        val s = 240
        val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s); d.draw(Canvas(b)); return b
    }
    private fun alpha(b: Bitmap, x: Float, y: Float) = (b.getPixel((x / 24 * 240).toInt(), (y / 24 * 240).toInt()) ushr 24)

    @Test fun checkedBodyIsSolid() {
        val b = render(R.drawable.cb_checked)
        for ((x, y) in listOf(7.5f to 7.5f, 16.5f to 16.5f, 7.5f to 16.5f, 16.5f to 7.5f, 12f to 6.5f, 6.5f to 12f, 17.5f to 12f))
            assertEquals("solid at $x,$y", 255, alpha(b, x, y))
        assertEquals(0, alpha(b, 2f, 2f)); assertEquals(0, alpha(b, 22f, 22f))
    }

    @Test fun checkIsCutOutOfTheSolidBox() {
        val b = render(R.drawable.cb_checked)
        assertTrue(alpha(b, 13.2f, 13.0f) < 40)
        assertTrue(alpha(b, 10.2f, 13.9f) < 40)
    }

    @Test fun uncheckedIsOutlineOnly() {
        assertEquals("centre empty", 0, alpha(render(R.drawable.cb_unchecked), 12f, 12f))
    }

    @Test fun selectorUsesSolidForChecked() {
        val b = render(R.drawable.cb_selector, intArrayOf(android.R.attr.state_checked))
        assertEquals(255, alpha(b, 7.5f, 7.5f))
    }
}
