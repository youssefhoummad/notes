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

    private fun layoutOf(v: SingleSurfaceEditText, t: CharSequence) =
        android.text.StaticLayout.Builder.obtain(t, 0, t.length, v.paint, 1000)
            .setIncludePad(true).build()

    @Test fun gapSpanIsOnceAndWholeDocument() {
        val v = view(Block.Text("one"), Block.Text("two"))
        val t = v.text!!
        val gs = t.getSpans(0, t.length, ParaGapSpan::class.java)
        assertEquals(1, gs.size)
        assertEquals(0, t.getSpanStart(gs[0])); assertEquals(t.length, t.getSpanEnd(gs[0]))
        v.ensureGapSpan(t)
        assertEquals(1, t.getSpans(0, t.length, ParaGapSpan::class.java).size)
    }

    @Test fun spaceAfterBlockAndSmallerInsideList() {
        val v = view(Block.Text("one"),
            Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", false)), Block.Checklist.KIND_BULLET),
            Block.Text("two"))
        val withCopy = android.text.SpannableStringBuilder(v.text!!)
        val noCopy = android.text.SpannableStringBuilder(v.text!!)
        noCopy.getSpans(0, noCopy.length, ParaGapSpan::class.java).forEach { noCopy.removeSpan(it) }
        val a = layoutOf(v, withCopy)
        val b = layoutOf(v, noCopy)
        assertEquals(a.lineCount, b.lineCount)
        fun h(l: android.text.Layout, i: Int) = l.getLineBottom(i) - l.getLineTop(i)
        val d0 = h(a, 0) - h(b, 0); val d1 = h(a, 1) - h(b, 1); val d2 = h(a, 2) - h(b, 2)
        // same text height, so the difference between a block end and a list-internal line is exactly the gap difference
        assertEquals(DocRender.blockGapPx - DocRender.listItemGapPx, d0 - d1)
        assertEquals(d0, d2)
        assertTrue(DocRender.blockGapPx > DocRender.listItemGapPx && DocRender.listItemGapPx > 0)
    }

    @Test fun attachmentRowsAreNotInflatedBySpacing() {
        val v = view(Block.Image("t_img.png"), Block.Text("after"))
        val t = v.text!!
        val sp = t.getSpans(0, t.length, ImageAttachSpan::class.java)[0]
        val lh = v.layout.getLineBottom(0) - v.layout.getLineTop(0)
        assertTrue("not shrunk: $lh", lh >= sp.height() + DocRender.blockGapPx)
        assertTrue("not inflated by line spacing: $lh", lh <= sp.height() + DocRender.blockGapPx + (DocRender.bodyPx * 1.5f).toInt())
    }

    @Test fun textLinesGetSpacing() {
        val v = view(Block.Text("one"), Block.Text("two"))
        val t = android.text.SpannableStringBuilder(v.text!!)
        t.getSpans(0, t.length, ParaGapSpan::class.java).forEach { t.removeSpan(it) }
        val plain = layoutOf(v, t)
        val spaced = v.layout
        val base = plain.getLineBottom(0) - plain.getLineTop(0)
        val now = spaced.getLineBottom(0) - spaced.getLineTop(0)
        assertTrue("line is taller by about 55% plus the gap: $base -> $now", now >= base * 1.5 + DocRender.blockGapPx - 2)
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

    /** Canvas that records what is drawn (works whatever the graphics mode). */
    private class Rec(bmp: Bitmap) : Canvas(bmp) {
        val roundRectColors = mutableListOf<Int>()
        val texts = mutableListOf<String>()
        override fun drawRoundRect(r: android.graphics.RectF, rx: Float, ry: Float, p: Paint) {
            roundRectColors += p.color; super.drawRoundRect(r, rx, ry, p)
        }
        override fun drawText(t: String, x: Float, y: Float, p: Paint) {
            texts += t; super.drawText(t, x, y, p)
        }
    }

    private fun drawAudio(playing: Boolean, pos: Long, peaks: FloatArray?): Rec {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        DocRender.bind(ctx, 0)
        DocRender.contentWidthPx = 900
        val path = "t_clip.m4a"
        if (peaks != null) DocRender.putPeaks(path, peaks)
        DocRender.playingPath = if (playing) path else null
        DocRender.playbackPositionMs = { pos }
        val rec = Rec(Bitmap.createBitmap(900, DocRender.audioRowPx, Bitmap.Config.ARGB_8888))
        AudioAttachSpan(path, 10_000).draw(rec, "\uFFFC", 0, 1, 0f, 0, 0, DocRender.audioRowPx, Paint())
        return rec
    }

    @Test fun audioRowShowsProgressAndTimeWhilePlaying() {
        val peaks = FloatArray(40) { 0.2f + 0.8f * (it % 5) / 4f }
        val idle = drawAudio(false, 0, peaks)
        val start = drawAudio(true, 0, peaks)
        val mid = drawAudio(true, 5000, peaks)
        val end = drawAudio(true, 10_000, peaks)
        val acc = DocRender.accent
        fun filled(r: Rec) = r.roundRectColors.count { it == acc }
        assertEquals(40, idle.roundRectColors.size - 1) // 40 bars + the row background
        assertEquals(0, filled(idle)); assertEquals(0, filled(start))
        assertEquals(20, filled(mid)); assertEquals(40, filled(end))
        assertEquals("\u200E0:10\u200E", idle.texts.single())
        assertEquals("\u200E0:00 / 0:10\u200E", start.texts.single())
        assertEquals("\u200E0:05 / 0:10\u200E", mid.texts.single())
    }
}
