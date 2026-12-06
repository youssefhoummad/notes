package com.temzit.notes.doc

import android.text.Layout
import android.view.View
import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.TestKit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Stage 2: the single surface renders the whole note in one EditText with
 *  per-paragraph direction, heading sizes and list markers - and selection
 *  stays the framework's own (no custom selection code exists). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real native layout: margin/leading spans included
@Config(sdk = [34])
class SurfaceRenderTest {

    private lateinit var v: SingleSurfaceEditText

    private fun rich(): List<Block> = listOf(
        Block.Text("عنوان الملاحظة", heading = 1),
        Block.Text("نص عادي بالعربية يمتد على سطر أو أكثر للتجربة"),
        Block.Text("English paragraph for direction"),
        Block.Text("اقتباس", quote = true),
        Block.Checklist(mutableListOf(CheckItem("أول", false), CheckItem("ثانٍ", true)), Block.Checklist.KIND_NUMBER),
        Block.Checklist(mutableListOf(CheckItem("مهمة", false)), Block.Checklist.KIND_CHECK),
        Block.Image("img/none.jpg", drawing = false, size = 0),
        Block.Audio("aud/none.m4a", 61000L))

    @Before
    fun setup() {
        TestKit.reset()
        v = SingleSurfaceEditText(TestKit.app)
        v.bindRender(0)
        DocRender.contentWidthPx = 1000
    }

    private fun lay(blocks: List<Block> = rich(), widthPx: Int = 1080) {
        v.setBlocks(blocks)
        v.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, widthPx, v.measuredHeight)
    }

    @Test
    fun wholeNoteIsOneEditableText() {
        lay()
        val s = v.text.toString()
        val lines = s.split('\n')
        // 1+1+1+1+2+1+1+1 = 9 content lines + terminator = 10 split parts
        assertEquals(10, lines.size)
        assertTrue(s.endsWith("\n"))
        assertTrue(s.contains(DocConverter.ATTACH))
    }

    @Test
    fun paragraphDirectionFollowsContent() {
        lay()
        val l = v.layout
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.getParagraphDirection(0)) // Arabic heading
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.getParagraphDirection(1)) // Arabic body
        assertEquals(Layout.DIR_LEFT_TO_RIGHT, l.getParagraphDirection(2)) // English body
        assertEquals(Layout.DIR_RIGHT_TO_LEFT, l.getParagraphDirection(3)) // Arabic quote
    }

    @Test
    fun headingLineIsTallerThanBody() {
        lay()
        val l = v.layout
        val headingH = l.getLineBottom(0) - l.getLineTop(0)
        val bodyH = l.getLineBottom(1) - l.getLineTop(1)
        assertTrue("heading $headingH should exceed body $bodyH", headingH > bodyH)
    }

    @Test
    fun numberListSpansAreNumbered() {
        lay()
        val t = v.text!!
        val spans = t.getSpans(0, t.length, ListSpan::class.java)
            .filter { it.kind == Block.Checklist.KIND_NUMBER }
            .sortedBy { t.getSpanStart(it) }
        assertEquals(2, spans.size)
        assertEquals(1, spans[0].number)
        assertEquals(2, spans[1].number)
    }

    @Test
    fun quoteAddsStartSideMargin() {
        // same LTR text twice: quoted vs plain; the text's actual x position
        // (not getLineLeft, which includes the margin) must shift by the margin
        lay(listOf(
            Block.Text("Quote line sample"),
            Block.Text("Quote line sample", quote = true)))
        val l = v.layout
        val s = v.text!!.toString()
        val plainOff = s.indexOf("Quote")
        val quoteOff = s.indexOf("Quote", plainOff + 1)
        assertEquals(DocRender.quoteMarginPx.toFloat(),
            l.getPrimaryHorizontal(quoteOff) - l.getPrimaryHorizontal(plainOff), 1.5f)
    }

    @Test
    fun bulletAddsStartSideMargin() {
        lay(listOf(
            Block.Text("Bullet line sample"),
            Block.Checklist(mutableListOf(CheckItem("Bullet line sample", false)), Block.Checklist.KIND_BULLET)))
        val l = v.layout
        val s = v.text!!.toString()
        val plainOff = s.indexOf("Bullet")
        val itemOff = s.indexOf("Bullet", plainOff + 1)
        assertEquals(DocRender.listMarginPx.toFloat(),
            l.getPrimaryHorizontal(itemOff) - l.getPrimaryHorizontal(plainOff), 1.5f)
    }

    @Test
    fun checkboxAddsWiderStartSideMarginThanBullet() {
        lay(listOf(
            Block.Text("Check line sample"),
            Block.Checklist(mutableListOf(CheckItem("Check line sample", false)), Block.Checklist.KIND_CHECK)))
        val l = v.layout
        val s = v.text!!.toString()
        val plainOff = s.indexOf("Check")
        val itemOff = s.indexOf("Check", plainOff + 1)
        // the text of a check line starts past edge inset + box + text gap,
        // so the box never touches the text
        assertEquals(DocRender.checkMarginPx.toFloat(),
            l.getPrimaryHorizontal(itemOff) - l.getPrimaryHorizontal(plainOff), 1.5f)
        assertTrue(DocRender.checkMarginPx >= DocRender.listGapPx + DocRender.checkBoxPx + DocRender.listGapPx)
    }

    @Test
    fun surfaceRoundTripsBackToBlocks() {
        // no adjacent attribute-equal text blocks (canonical form)
        val blocks = listOf(
            Block.Text("عنوان", heading = 2),
            Block.Text("اقتباس", quote = true),
            Block.Checklist(mutableListOf(CheckItem("أول", false), CheckItem("ثانٍ", true)), Block.Checklist.KIND_NUMBER),
            Block.Checklist(mutableListOf(CheckItem("مهمة", true)), Block.Checklist.KIND_CHECK),
            Block.Image("img/none.jpg", drawing = false, size = 1),
            Block.Audio("aud/none.m4a", 61000L),
            Block.Text("آخر سطر"))
        lay(blocks)
        assertEquals(blocks, v.toBlocks())
    }

    @Test
    fun attachmentLinesCarryTheirSpans() {
        lay()
        val s = v.text!!.toString()
        val t = v.text!!
        val ip = s.indexOf(DocConverter.ATTACH)
        val ap = s.indexOf(DocConverter.ATTACH, ip + 1)
        assertTrue(ip >= 0 && ap > ip)
        assertEquals("img/none.jpg",
            t.getSpans(ip, ip + 1, ImageAttachSpan::class.java).single().path)
        assertEquals("aud/none.m4a",
            t.getSpans(ap, ap + 1, AudioAttachSpan::class.java).single().path)
    }
}
