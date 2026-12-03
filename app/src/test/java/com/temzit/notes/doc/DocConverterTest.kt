package com.temzit.notes.doc

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.temzit.notes.Block
import com.temzit.notes.CheckItem
import com.temzit.notes.InlineStyles
import com.temzit.notes.Markdown
import com.temzit.notes.Note
import com.temzit.notes.StyleRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stage 1 of the single-surface editor: the block <-> document converter
 *  must round-trip every block kind exactly, so the saved format and
 *  Markdown import/export keep working unchanged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DocConverterTest {

    private fun canon(blocks: List<Block>): List<Block> {
        blocks.filterIsInstance<Block.Text>().forEach { InlineStyles.normalize(it.spans, it.text.length) }
        return blocks
    }

    private fun roundTrip(blocks: List<Block>) = DocConverter.toBlocks(DocConverter.toDoc(blocks))

    private fun assertRT(blocks: List<Block>) {
        val c = canon(blocks)
        assertEquals(c, roundTrip(c))
    }

    /** Text + sorted span descriptors: identity for the fixpoint check. */
    private fun sig(d: Spanned): String {
        val spans = d.getSpans(0, d.length, Any::class.java).map { sp ->
            val desc = when (sp) {
                is HeadingSpan -> "H${sp.level}"
                is QuoteSpan -> "Q"
                is ListSpan -> "L${sp.kind}:${if (sp.done) 1 else 0}"
                is ParaBoldSpan -> "PB"
                is ParaItalicSpan -> "PI"
                is ParaStrikeSpan -> "PS"
                is ImageAttachSpan -> "IMG(${sp.path},${sp.drawing},${sp.size})"
                is AudioAttachSpan -> "AUD(${sp.path},${sp.durationMs})"
                is StyleSpan -> "ST${sp.style}"
                is StrikethroughSpan -> "SK"
                is UnderlineSpan -> "U"
                else -> sp.javaClass.simpleName
            }
            "$desc[${d.getSpanStart(sp)},${d.getSpanEnd(sp)}]"
        }.sorted()
        return d.toString() + "|" + spans.joinToString(",")
    }

    @Test
    fun emptyDocYieldsOneEmptyTextBlock() {
        assertEquals(listOf(Block.Text("")), DocConverter.toBlocks(SpannableStringBuilder("")))
    }

    @Test
    fun emptyBlocksProduceEmptyDoc() {
        val d = DocConverter.toDoc(emptyList())
        assertEquals("", d.toString())
        assertEquals(listOf(Block.Text("")), DocConverter.toBlocks(d))
    }

    @Test
    fun docTextLayoutEndsEveryLineWithNewline() {
        val d = DocConverter.toDoc(listOf(Block.Text("a"), Block.Text("b", heading = 1)))
        assertEquals("a\nb\n", d.toString())
    }

    @Test
    fun plainTextRoundTrip() = assertRT(listOf(Block.Text("hello world")))

    @Test
    fun arabicTextRoundTrip() = assertRT(listOf(
        Block.Text("ملاحظة بالعربية من اليمين إلى اليسار"),
        Block.Text("عنوان عربي", heading = 1)))

    @Test
    fun headingsQuoteAndParagraphStylesRoundTrip() = assertRT(listOf(
        Block.Text("عنوان رئيسي", heading = 1),
        Block.Text("عنوان فرعي", heading = 3),
        Block.Text("اقتباس مهم", quote = true),
        Block.Text("غامق كامل", bold = true),
        Block.Text("مائل ويتوسطه خط", italic = true, strike = true),
        Block.Text("عادي بعدها")))

    @Test
    fun emptyStyledLineKeepsItsStyle() = assertRT(listOf(
        Block.Text("قبل"),
        Block.Text("", heading = 2, quote = true),
        Block.Text("بعد")))

    @Test
    fun internalNewlinesStayOneBlock() = assertRT(listOf(
        Block.Text("أول\nثانٍ\nثالث")))

    @Test
    fun adjacentEqualAttrTextBlocksMerge() {
        val rt = roundTrip(listOf(Block.Text("a"), Block.Text("b")))
        assertEquals(listOf(Block.Text("a\nb")), rt)
    }

    @Test
    fun inlineStylesRoundTrip() {
        val t = Block.Text("كلمة عربية وأخرى")
        t.spans.add(StyleRange(0, 5, InlineStyles.BOLD))
        t.spans.add(StyleRange(6, 11, InlineStyles.UNDERLINE))
        t.spans.add(StyleRange(2, 4, InlineStyles.STRIKE))
        t.spans.add(StyleRange(12, 16, InlineStyles.ITALIC))
        assertRT(listOf(t))
    }

    @Test
    fun inlineStyleAcrossInternalNewline() {
        val t = Block.Text("ab\ncd")
        t.spans.add(StyleRange(1, 4, InlineStyles.BOLD)) // 'b', newline, 'c'
        assertRT(listOf(t))
    }

    @Test
    fun checklistKindsAndDoneStatesRoundTrip() = assertRT(listOf(
        Block.Checklist(mutableListOf(CheckItem("حليب", true), CheckItem("خبز", false)), Block.Checklist.KIND_CHECK),
        Block.Text("بين القوائم"),
        Block.Checklist(mutableListOf(CheckItem("نقطة", false), CheckItem("ثانية", false)), Block.Checklist.KIND_BULLET),
        Block.Checklist(mutableListOf(CheckItem("أول", false), CheckItem("ثانٍ", true)), Block.Checklist.KIND_NUMBER)))

    @Test
    fun consecutiveListsOfDifferentKindsStaySeparate() = assertRT(listOf(
        Block.Checklist(mutableListOf(CheckItem("أ", false)), Block.Checklist.KIND_BULLET),
        Block.Checklist(mutableListOf(CheckItem("ب", false)), Block.Checklist.KIND_NUMBER)))

    @Test
    fun emptyChecklistItemsSurvive() = assertRT(listOf(
        Block.Checklist(mutableListOf(CheckItem("أ", false), CheckItem("", true), CheckItem("", false)),
            Block.Checklist.KIND_CHECK)))

    @Test
    fun attachmentsRoundTrip() = assertRT(listOf(
        Block.Image("img/1.jpg", drawing = false, size = 2),
        Block.Image("img/d.png", drawing = true),
        Block.Audio("aud/a.m4a", 54321L),
        Block.Text("بعد الوسائط")))

    @Test
    fun trailingEmptyTextBlockMergesIntoTrailingNewline() {
        // canonical form: an attribute-equal empty text block after another
        // text block is the same as a trailing newline inside it
        val rt = roundTrip(listOf(Block.Text("محتوى"), Block.Text("")))
        assertEquals(listOf(Block.Text("محتوى\n")), rt)
        // and the merged form is a fixpoint
        assertEquals(rt, roundTrip(rt))
    }

    @Test
    fun emptyStyledTrailingLineKeepsStyle() = assertRT(listOf(
        Block.Text("قبل"), Block.Text("", quote = true)))

    @Test
    fun docIsAFixpoint() {
        val blocks = listOf(
            Block.Text("عنوان", heading = 1),
            Block.Text("نص عادي"),
            Block.Checklist(mutableListOf(CheckItem("مهمة", true)), Block.Checklist.KIND_CHECK),
            Block.Image("img/x.jpg", drawing = false, size = 1),
            Block.Audio("aud/y.m4a", 1000L),
            Block.Text("اقتباس", quote = true))
        val d1 = DocConverter.toDoc(blocks)
        val d2 = DocConverter.toDoc(DocConverter.toBlocks(d1))
        assertEquals(sig(d1), sig(d2))
    }

    @Test
    fun markdownUnchangedByRoundTrip() {
        val n = Note(title = "تجربة")
        n.blocks.add(Block.Text("عنوان", heading = 2))
        n.blocks.add(Block.Text("نص عادي"))
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("مهمة", true), CheckItem("ثانية", false))))
        n.blocks.add(Block.Text("اقتباس", quote = true))
        val md1 = Markdown.toMarkdown(n)
        val n2 = Note(title = n.title)
        n2.blocks = roundTrip(n.blocks)
        assertEquals(md1, Markdown.toMarkdown(n2))
    }

    @Test
    fun attachmentCharsOccupyTheirOwnLine() {
        val d = DocConverter.toDoc(listOf(Block.Image("a.jpg"), Block.Audio("b.m4a", 5L)))
        assertEquals("${DocConverter.ATTACH}\n${DocConverter.ATTACH}\n", d.toString())
        assertTrue(d.getSpans(0, 1, ImageAttachSpan::class.java).isNotEmpty())
        assertTrue(d.getSpans(2, 3, AudioAttachSpan::class.java).isNotEmpty())
    }
}
