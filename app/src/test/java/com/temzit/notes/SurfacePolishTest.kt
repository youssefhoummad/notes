package com.temzit.notes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import com.temzit.notes.doc.AudioAttachSpan
import com.temzit.notes.doc.DocRender
import com.temzit.notes.doc.ImageAttachSpan
import com.temzit.notes.doc.ListSpan
import com.temzit.notes.doc.ParaGapSpan
import com.temzit.notes.doc.SingleSurfaceEditText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** First-device-test feedback: spacing, number marker, image sizing, audio row.
 *  Robolectric only: real pixel and bidi behavior still needs a device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SurfacePolishTest {

    private fun view(vararg b: Block): SingleSurfaceEditText {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val v = SingleSurfaceEditText(android.view.ContextThemeWrapper(ctx, R.style.Theme_Notes3))
        v.bindRender(0)
        v.setBlocks(b.toList())
        v.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, 1000, v.measuredHeight)
        return v
    }

    private fun lineH(v: SingleSurfaceEditText, i: Int) = v.layout.getLineBottom(i) - v.layout.getLineTop(i)

    @Test fun gapSpanIsOnceAndWholeDocument() {
        val v = view(Block.Text("one"), Block.Text("two"))
        val t = v.text!!
        val gs = t.getSpans(0, t.length, ParaGapSpan::class.java)
        assertEquals(1, gs.size)
        assertEquals(0, t.getSpanStart(gs[0])); assertEquals(t.length, t.getSpanEnd(gs[0]))
        t.insert(t.length, "x")
        assertEquals(1, t.getSpans(0, t.length, ParaGapSpan::class.java).size)
    }

    @Test fun spaceAfterBlockAndSmallerInsideList() {
        val v = view(Block.Text("one"),
            Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", false)), Block.Checklist.KIND_BULLET),
            Block.Text("two"))
        val t = v.text!!
        val withGap = (0 until v.layout.lineCount).map { lineH(v, it) }
        t.getSpans(0, t.length, ParaGapSpan::class.java).forEach { t.removeSpan(it) }
        v.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val noGap = (0 until v.layout.lineCount).map { lineH(v, it) }
        assertEquals(withGap.size, noGap.size)
        // line 0 = paragraph "one": full gap; line 1 = list item "a": followed by item "b": small gap;
        // line 2 = item "b": last of the list: full gap
        assertEquals(DocRender.blockGapPx, withGap[0] - noGap[0])
        assertEquals(DocRender.listItemGapPx, withGap[1] - noGap[1])
        assertEquals(DocRender.blockGapPx, withGap[2] - noGap[2])
        assertTrue(DocRender.blockGapPx > DocRender.listItemGapPx && DocRender.listItemGapPx > 0)
    }

    @Test fun lineSpacingMultiplierIsSet() {
        val v = view(Block.Text("one"))
        assertEquals(1.55f, v.lineSpacingMultiplier, 0.001f)
    }

    @Test fun numberMarkerKeepsDotAfterNumber() {
        val l = ListSpan.numberLabel(12)
        assertEquals("\u200E12.\u200E", l)
        assertTrue(l.indexOf('1') < l.indexOf('.'))
    }

    @Test fun imageHeightKnownBeforeDecode() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val name = "t_img.png"
        val bmp = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        MediaFiles.file(ctx, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        DocRender.bind(ctx, 0)
        DocRender.contentWidthPx = 800
        DocRender.clearBitmaps()
        val sp = ImageAttachSpan(name, false, 0)
        assertNull(DocRender.bitmap(name))
        val before = sp.height()
        assertEquals(400, before) // 800 * 50/100 from the header, bitmap not decoded yet
        DocRender.putBitmap(name, bmp)
        assertEquals(before, sp.height()) // the line height does not change when the bitmap arrives
    }

    @Test fun clockIsWesternDigits() {
        assertEquals("1:05", DocRender.clock(65_000))
        assertEquals("0:00", DocRender.clock(-5))
    }

    private fun drawAudio(playing: Boolean, pos: Long, peaks: FloatArray?): Bitmap {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        DocRender.bind(ctx, 0)
        DocRender.contentWidthPx = 900
        val path = "t_clip.m4a"
        if (peaks != null) DocRender.putPeaks(path, peaks)
        DocRender.playingPath = if (playing) path else null
        DocRender.playbackPositionMs = { pos }
        val bmp = Bitmap.createBitmap(900, DocRender.audioRowPx, Bitmap.Config.ARGB_8888)
        AudioAttachSpan(path, 10_000).draw(Canvas(bmp), "\uFFFC", 0, 1, 0f, 0, 0, DocRender.audioRowPx, Paint())
        return bmp
    }

    @Test fun audioRowShowsProgressAndTimeWhilePlaying() {
        val peaks = FloatArray(40) { 0.2f + 0.8f * (it % 5) / 4f }
        val idle = drawAudio(false, 0, peaks)
        val start = drawAudio(true, 0, peaks)
        val mid = drawAudio(true, 5000, peaks)
        val end = drawAudio(true, 10_000, peaks)
        fun same(a: Bitmap, b: Bitmap) = a.sameAs(b)
        assertFalse("pause icon + time differ from idle", same(idle, start))
        assertFalse("position change redraws (seconds + progress)", same(start, mid))
        assertFalse(same(mid, end))
    }
}
