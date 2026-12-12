package com.temzit.notes

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The weight chips wrap to a second row instead of shrinking, and never
 *  break their digits (his report of "6 / 0 / 0" stacked). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class WeightChipsTest {

    @Test
    fun chipsThatDoNotFitMoveToTheNextRow() {
        val widths = listOf(80, 80, 80, 80, 80)
        val rows = WeightChips.pack(widths, 200, 8)
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), rows)
    }

    @Test
    fun everyChipStaysAtItsFullWidth() {
        val rows = WeightChips.pack(listOf(120, 120, 60), 200, 8)
        assertEquals(listOf(listOf(0), listOf(1, 2)), rows)
    }

    @Test
    fun aSingleChipWiderThanTheRowStillGetsItsOwnRow() {
        val rows = WeightChips.pack(listOf(300, 40), 200, 8)
        assertEquals(listOf(listOf(0), listOf(1)), rows)
    }

    @Test
    fun theSettingsChipsAreNotSqueezed() {
        TestKit.reset(Lang.AR, welcomeSeen = true)
        val a = Robolectric.buildActivity(SettingsActivity::class.java)
            .create().start().resume().visible().get()
        TestKit.settle(500)
        val box = a.findViewById<LinearLayout>(R.id.weightRow)
        assertTrue("chips built", box.childCount > 0)
        var chips = 0
        for (i in 0 until box.childCount) {
            val row = box.getChildAt(i) as LinearLayout
            assertTrue("row $i is not empty", row.childCount > 0)
            for (j in 0 until row.childCount) {
                val tv = row.getChildAt(j) as TextView
                chips++
                assertEquals("one line: ${tv.text}", 1, tv.lineCount)
                tv.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                assertTrue("not squeezed: ${tv.text} ${tv.width} < ${tv.measuredWidth}",
                    tv.width >= tv.measuredWidth)
            }
        }
        assertEquals("one chip per offered weight", FontScale.availableWeights(a).size, chips)
        // every offered chip is one this font can actually show
        val offered = FontScale.availableWeights(a)
        for (i in 0 until box.childCount) {
            val row = box.getChildAt(i) as LinearLayout
            for (j in 0 until row.childCount) {
                val tv = row.getChildAt(j) as TextView
                assertTrue("offered ${tv.text}", (tv.text.toString().toInt()) in offered)
            }
        }
    }
}
