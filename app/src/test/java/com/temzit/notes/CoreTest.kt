package com.temzit.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    @Test
    fun blocksJsonRoundTrip() {
        val n = Note(title = "تجربة")
        n.blocks.add(Block.Text("نص عادي"))
        n.blocks.add(Block.Text("عنوان", heading = 1, bold = true, italic = true, strike = true))
        n.blocks.add(Block.Image("a.jpg", drawing = true))
        n.blocks.add(Block.Audio("b.m4a", 12345))
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("أول", true), CheckItem("ثاني", false))))

        val parsed = Note.parseBlocks(n.blocksJson())
        assertEquals(5, parsed.size)
        val t = parsed[1] as Block.Text
        assertTrue(t.heading == 1 && t.bold && t.italic && t.strike)
        assertEquals("عنوان", t.text)
        assertEquals("a.jpg", (parsed[2] as Block.Image).path)
        assertTrue((parsed[2] as Block.Image).drawing)
        assertEquals(12345L, (parsed[3] as Block.Audio).durationMs)
        val cl = parsed[4] as Block.Checklist
        assertEquals(2, cl.items.size)
        assertTrue(cl.items[0].done)
    }

    @Test
    fun markdownExportShape() {
        val n = Note(title = "قائمة")
        n.blocks.add(Block.Text("مقدمة"))
        n.blocks.add(Block.Text("قسم", heading = 2))
        n.blocks.add(Block.Text("مهم", bold = true))
        n.blocks.add(Block.Text("ملغي", strike = true))
        n.blocks.add(Block.Image("x.png"))
        n.blocks.add(Block.Audio("y.m4a"))
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("حليب", false), CheckItem("خبز", true))))
        val md = Markdown.toMarkdown(n)
        assertTrue(md.startsWith("# قائمة"))
        assertTrue(md.contains("## قسم"))
        assertTrue(md.contains("**مهم**"))
        assertTrue(md.contains("~~ملغي~~"))
        assertTrue(md.contains("![](media/x.png)"))
        assertTrue(md.contains("[تسجيل صوتي](media/y.m4a)"))
        assertTrue(md.contains("- [ ] حليب"))
        assertTrue(md.contains("- [x] خبز"))
    }

    @Test
    fun noteStats() {
        val n = Note()
        n.blocks.add(Block.Text("أبج"))
        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("١", true), CheckItem("٢", false), CheckItem("٣", true))))
        assertEquals(1, 0 + n.blocks.filterIsInstance<Block.Checklist>().size)
        assertEquals(2 to 3, n.checklistStats())
        assertTrue(n.hasChecklist())
        assertEquals("a.jpg", run { n.blocks.add(Block.Image("a.jpg")); n.firstImage() })
        assertEquals(3 + 3, n.charCount())
        assertTrue(!n.isEmpty())
    }

    @Test
    fun typeMigration() {
        // pure checklist -> task
        val taskBlocks = mutableListOf<Block>(Block.Checklist(mutableListOf(CheckItem("حليب", false))))
        assertEquals(Note.TYPE_TASK, Note.suggestType(taskBlocks))
        // text only -> note
        val textBlocks = mutableListOf<Block>(Block.Text("مرحبا"))
        assertEquals(Note.TYPE_NOTE, Note.suggestType(textBlocks))
        // text + checklist -> stays a note
        val mixed = mutableListOf<Block>(Block.Text("عنوان"), Block.Checklist(mutableListOf(CheckItem("x", true))))
        assertEquals(Note.TYPE_NOTE, Note.suggestType(mixed))
        // empty checklist only -> note
        val emptyCl = mutableListOf<Block>(Block.Checklist(mutableListOf(CheckItem("", false))))
        assertEquals(Note.TYPE_NOTE, Note.suggestType(emptyCl))
        // image + checklist -> note
        val img = mutableListOf<Block>(Block.Image("a.jpg"), Block.Checklist(mutableListOf(CheckItem("x", false))))
        assertEquals(Note.TYPE_NOTE, Note.suggestType(img))
    }

    @Test
    fun durationFormat() {
        assertEquals("0:05", Fmt.duration(5000))
        assertEquals("1:30", Fmt.duration(90000))
    }

    @Test
    fun inlineStyleRanges() {
        val spans = mutableListOf<StyleRange>()
        InlineStyles.add(spans, InlineStyles.BOLD, 2, 5)
        assertTrue(InlineStyles.covered(spans, InlineStyles.BOLD, 2, 5))
        assertFalse(InlineStyles.covered(spans, InlineStyles.BOLD, 2, 6))
        assertFalse(InlineStyles.covered(spans, InlineStyles.ITALIC, 2, 5))
        // adjacent ranges merge
        InlineStyles.add(spans, InlineStyles.BOLD, 5, 8)
        assertTrue(InlineStyles.covered(spans, InlineStyles.BOLD, 2, 8))
        assertEquals(1, spans.count { it.kind == InlineStyles.BOLD })
        // remove the middle: splits into two
        InlineStyles.remove(spans, InlineStyles.BOLD, 4, 6)
        assertTrue(InlineStyles.covered(spans, InlineStyles.BOLD, 2, 4))
        assertTrue(InlineStyles.covered(spans, InlineStyles.BOLD, 6, 8))
        assertFalse(InlineStyles.covered(spans, InlineStyles.BOLD, 3, 7))
        assertEquals(2, spans.count { it.kind == InlineStyles.BOLD })
        // toggle on uncovered range adds
        InlineStyles.toggle(spans, InlineStyles.ITALIC, 0, 3)
        assertTrue(InlineStyles.covered(spans, InlineStyles.ITALIC, 0, 3))
        // toggle on covered range removes
        InlineStyles.toggle(spans, InlineStyles.ITALIC, 0, 3)
        assertFalse(InlineStyles.covered(spans, InlineStyles.ITALIC, 0, 3))
    }

    @Test
    fun wordAroundArabic() {
        val t = "مرحبا بالعالم"
        assertEquals(0 to 5, InlineStyles.wordAround(t, 2))
        assertEquals(6 to 13, InlineStyles.wordAround(t, 8))
        // cursor right after a word selects that word
        assertEquals(0 to 5, InlineStyles.wordAround(t, 5))
        // cursor between two spaces: empty range
        assertEquals(1 to 1, InlineStyles.wordAround("  مرحبا", 1))
    }

    @Test
    fun blocksJsonKeepsSpansAndImageSize() {
        val t = Block.Text("hello world")
        InlineStyles.add(t.spans, InlineStyles.BOLD, 0, 5)
        InlineStyles.add(t.spans, InlineStyles.STRIKE, 6, 11)
        InlineStyles.add(t.spans, InlineStyles.UNDERLINE, 0, 11)
        val img = Block.Image("a.png", drawing = true, size = 2)
        val n = Note(title = "x", blocks = mutableListOf(t, img))
        val parsed = Note.parseBlocks(n.blocksJson())
        val pt = parsed[0] as Block.Text
        assertTrue(InlineStyles.covered(pt.spans, InlineStyles.BOLD, 0, 5))
        assertTrue(InlineStyles.covered(pt.spans, InlineStyles.STRIKE, 6, 11))
        assertFalse(InlineStyles.covered(pt.spans, InlineStyles.ITALIC, 0, 5))
        assertTrue(InlineStyles.covered(pt.spans, InlineStyles.UNDERLINE, 0, 11))
        val pi = parsed[1] as Block.Image
        assertEquals(2, pi.size)
        assertTrue(pi.drawing)
        // old notes without spans/size still parse
        val old = Note.parseBlocks("[{\"t\":\"text\",\"text\":\"hi\"},{\"t\":\"image\",\"path\":\"b.png\"}]")
        assertEquals(0, (old[0] as Block.Text).spans.size)
        assertEquals(0, (old[1] as Block.Image).size)
    }

    @Test
    fun headingLevelsRoundTrip() {
        val n = Note(blocks = mutableListOf(
            Block.Text("أ", heading = 1),
            Block.Text("ب", heading = 2),
            Block.Text("ج", heading = 3),
            Block.Text("د")
        ))
        val parsed = Note.parseBlocks(n.blocksJson())
        assertEquals(1, (parsed[0] as Block.Text).heading)
        assertEquals(2, (parsed[1] as Block.Text).heading)
        assertEquals(3, (parsed[2] as Block.Text).heading)
        assertEquals(0, (parsed[3] as Block.Text).heading)
        // legacy boolean heading from v7 or older becomes level 1
        val legacy = Note.parseBlocks("[{\"t\":\"text\",\"text\":\"hi\",\"h\":true}]")
        assertEquals(1, (legacy[0] as Block.Text).heading)
    }

    @Test
    fun listKindsRoundTripAndMigration() {
        val n = Note(blocks = mutableListOf(
            Block.Checklist(mutableListOf(CheckItem("a", false)), Block.Checklist.KIND_BULLET),
            Block.Checklist(mutableListOf(CheckItem("b", false)), Block.Checklist.KIND_NUMBER),
            Block.Checklist(mutableListOf(CheckItem("c", true)), Block.Checklist.KIND_CHECK)
        ))
        val parsed = Note.parseBlocks(n.blocksJson())
        assertEquals(Block.Checklist.KIND_BULLET, (parsed[0] as Block.Checklist).kind)
        assertEquals(Block.Checklist.KIND_NUMBER, (parsed[1] as Block.Checklist).kind)
        assertEquals(Block.Checklist.KIND_CHECK, (parsed[2] as Block.Checklist).kind)
        // old checklists without a kind field stay checklists
        val legacy = Note.parseBlocks("[{\"t\":\"checklist\",\"items\":[{\"x\":\"z\",\"d\":false}]}]")
        assertEquals(Block.Checklist.KIND_CHECK, (legacy[0] as Block.Checklist).kind)
        // bullet/numbered lists alone never turn a note into a task
        val bullets = mutableListOf<Block>(Block.Checklist(mutableListOf(CheckItem("x", false)), Block.Checklist.KIND_BULLET))
        assertEquals(Note.TYPE_NOTE, Note.suggestType(bullets))
        val md = Markdown.toMarkdown(n)
        assertTrue(md.contains("- a"))
        assertTrue(md.contains("1. b"))
        assertTrue(md.contains("- [x] c"))
    }

    @Test
    fun taskCompletion() {
        val open1 = Note(blocks = mutableListOf(Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", true)))))
        val done1 = Note(blocks = mutableListOf(Block.Checklist(mutableListOf(CheckItem("a", true), CheckItem("b", true)))))
        val blankOnly = Note(blocks = mutableListOf(Block.Checklist(mutableListOf(CheckItem("", true)))))
        assertFalse(open1.isComplete())
        assertTrue(done1.isComplete())
        assertFalse(blankOnly.isComplete())
        // sorting: complete sinks, recency kept within each group
        val older = Note(blocks = mutableListOf(Block.Checklist(mutableListOf(CheckItem("x", false)))), updated = 1000)
        val newer = Note(blocks = mutableListOf(Block.Checklist(mutableListOf(CheckItem("y", false)))), updated = 2000)
        val sorted = listOf(done1, older, newer).sortedWith(compareBy({ it.isComplete() }, { -it.updated }))
        assertEquals(listOf(newer, older, done1), sorted)
    }

    @Test
    fun frontmatterParsing() {
        val lines = listOf("---", "title: قبل مراجعة الورد", "created: 1795597919574", "modified: 1795597919571", "---", "", "نص الملاحظة")
        val fm = Markdown.splitFrontmatter(lines)
        assertEquals(5, fm.bodyStart)
        assertEquals("قبل مراجعة الورد", fm.title)
        assertEquals(1795597919574L, fm.created)
        assertEquals(1795597919571L, fm.modified)
        assertEquals("نص الملاحظة", lines[fm.bodyStart + 1])
        // no frontmatter: body starts at 0
        val none = Markdown.splitFrontmatter(listOf("نص عادي", "---", "ليس ترويسة"))
        assertEquals(0, none.bodyStart)
        assertEquals(null, none.title)
        // unterminated block: treated as body
        val open = Markdown.splitFrontmatter(listOf("---", "title: x"))
        assertEquals(0, open.bodyStart)
    }

    @Test
    fun previewListMarkers() {
        val n = Note(blocks = mutableListOf(
            Block.Checklist(mutableListOf(CheckItem("b1", false)), Block.Checklist.KIND_BULLET),
            Block.Checklist(mutableListOf(CheckItem("n1", false), CheckItem("n2", false)), Block.Checklist.KIND_NUMBER),
            Block.Checklist(mutableListOf(CheckItem("c1", true)), Block.Checklist.KIND_CHECK)
        ))
        val p = n.preview()
        assertTrue(p.contains("• b1"))
        assertTrue(p.contains("1. n1"))
        assertTrue(p.contains("2. n2"))
        assertTrue(p.contains("☑ c1"))
        assertFalse(p.contains("☐ b1"))
        assertFalse(p.contains("☐ n1"))
    }

    @Test
    fun noteThemes() {
        // default theme on new notes, invalid indices fall back to default
        assertEquals(0, Note().theme)
        assertEquals(Themes.list[Themes.DEFAULT].bg, Themes.of(999).bg)
        // his v48 palette: 8 themes, each with an opaque light AND dark bg
        assertEquals(9, Themes.list.size)
        Themes.list.drop(1).forEach {
            assertEquals(0xFF, (it.bg ushr 24).toLong())
            assertEquals(0xFF, (it.bgDark ushr 24).toLong())
        }
        // the v48 remap covers every old stored index and lands inside the new list
        assertEquals(setOf(1, 2, 3, 4, 5, 6, 7), Themes.V48_REMAP.keys)
        assertTrue(Themes.V48_REMAP.values.all { it in 1 until Themes.list.size })
        // a theme alone keeps a note from being treated as empty
        val n = Note()
        n.theme = 2
        assertTrue(!n.isEmpty())
    }

    @Test
    fun importedTextMerge() {
        // consecutive plain paragraphs merge into one block, text intact
        val second = Block.Text("second para")
        second.spans.add(StyleRange(0, 6, InlineStyles.BOLD))
        val merged = Note.mergePlainTextBlocks(listOf(Block.Text("first para"), second))
        assertEquals(1, merged.size)
        val m = merged[0] as Block.Text
        assertEquals("first para\n\nsecond para", m.text)
        // inline styles survive with shifted offsets (10 + 2 = 12)
        assertEquals(1, m.spans.size)
        assertEquals(12, m.spans[0].start)
        assertEquals(18, m.spans[0].end)
        // headings are never merged
        assertEquals(3, Note.mergePlainTextBlocks(
            listOf(Block.Text("a"), Block.Text("h", heading = 2), Block.Text("b"))).size)
        // checklists, images and audio break the merge
        val cl = Block.Checklist(mutableListOf(CheckItem("x", false)))
        assertEquals(3, Note.mergePlainTextBlocks(listOf(Block.Text("a"), cl, Block.Text("b"))).size)
        assertEquals(3, Note.mergePlainTextBlocks(
            listOf(Block.Text("a"), Block.Image("/p.png"), Block.Text("b"))).size)
        // different block-level styles are not merged
        assertEquals(2, Note.mergePlainTextBlocks(
            listOf(Block.Text("plain"), Block.Text("bold", bold = true))).size)
        // several paragraphs collapse to one and merging is idempotent
        val once = Note.mergePlainTextBlocks(listOf(Block.Text("a"), Block.Text("b"), Block.Text("c")))
        assertEquals(1, once.size)
        assertEquals("a\n\nb\n\nc", (once[0] as Block.Text).text)
        assertEquals(1, Note.mergePlainTextBlocks(once).size)
        // a merge changes block count, so the DB migration rewrites only those notes
        assertEquals(1, Note.mergePlainTextBlocks(
            listOf(Block.Checklist(mutableListOf(CheckItem("task", false))))).size)
    }

    @Test
    fun quoteSupport() {
        // quote survives the JSON round trip
        val n = Note(title = "t", blocks = mutableListOf(Block.Text("quoted", quote = true)))
        val b = Note.parseBlocks(n.blocksJson())[0] as Block.Text
        assertTrue(b.quote)
        assertEquals("quoted", b.text)
        // a quote block never merges with plain paragraphs
        val merged = Note.mergePlainTextBlocks(listOf(Block.Text("plain"), Block.Text("q", quote = true)))
        assertEquals(2, merged.size)
        assertTrue((merged[1] as Block.Text).quote)
        // markdown export writes the "> " prefix, one per line
        val q = Note(blocks = mutableListOf(Block.Text("a\nb", quote = true)))
        assertEquals("> a\n> b", Markdown.toMarkdown(q).trim())
        // paste of markdown quote becomes one quote block with lines intact
        val md = "> line one\n> line two"
        assertTrue(Markdown.looksLikeMarkdown(md))
        val blocks = Markdown.parseForPaste(md)
        assertEquals(1, blocks.size)
        val pb = blocks[0] as Block.Text
        assertTrue(pb.quote)
        assertEquals("line one\nline two", pb.text)
        // "> ## x" keeps its heading inside the quote
        val h = Markdown.parseForPaste("> ## title")[0] as Block.Text
        assertTrue(h.quote)
        assertEquals(2, h.heading)
        assertEquals("title", h.text)
    }

    @Test
    fun mediaGcPolicy() {
        val now = 1_000_000_000L
        val files = listOf(
            "used.m4a" to (now - 60L * 60_000L),       // referenced: keep
            "old.m4a" to (now - 60L * 60_000L),        // unreferenced and old: delete
            "fresh.m4a" to (now - 2L * 60_000L),       // unreferenced but 2 min old: keep
            "edge.m4a" to (now - GcPolicy.MIN_AGE_MS)  // exactly at the limit: keep (not older)
        )
        val del = GcPolicy.deletable(files, setOf("used.m4a"), now)
        assertEquals(listOf("old.m4a"), del)
        // just past the limit it becomes deletable
        val past = GcPolicy.deletable(files, setOf("used.m4a"), now + 1000L)
        assertTrue(past.containsAll(listOf("old.m4a", "edge.m4a")))
        assertTrue(!past.contains("fresh.m4a"))
    }

    // ---------- undo / redo ----------

    @Test
    fun undoManager() {
        val u = UndoManager(cap = 3)
        assertFalse(u.canUndo())
        assertEquals(null, u.undo("a" to ""))
        u.push("a" to "1")
        u.push("b" to "2")
        // current state differs from the top snapshot: undo restores it
        assertEquals("b" to "2", u.undo("c" to "3"))
        assertTrue(u.canRedo())
        // redo returns the recorded current state
        assertEquals("c" to "3", u.redo("b" to "2"))
        // undoing the state equal to the top snapshot skips the duplicate
        assertEquals("a" to "1", u.undo("b" to "2"))
        assertEquals(null, u.undo("a" to "1"))
        // pushing a new state clears redo
        u.push("x" to "9")
        assertFalse(u.canRedo())
        // cap: only the newest 3 states survive
        val u2 = UndoManager(cap = 2)
        u2.push("1" to ""); u2.push("2" to ""); u2.push("3" to "")
        assertEquals("3" to "", u2.undo("4" to ""))
        assertEquals("2" to "", u2.undo("3" to ""))
        assertEquals(null, u2.undo("2" to ""))
        u2.clear()
        assertFalse(u2.canUndo())
    }

    @Test
    fun markdownLooksLikeMarkdown() {
        assertTrue(Markdown.looksLikeMarkdown("**bold**"))
        assertTrue(Markdown.looksLikeMarkdown("~~gone~~"))
        assertTrue(Markdown.looksLikeMarkdown("a *b* c"))
        assertTrue(Markdown.looksLikeMarkdown("# title"))
        assertTrue(Markdown.looksLikeMarkdown("## section\ntext"))
        assertTrue(Markdown.looksLikeMarkdown("- [ ] task"))
        assertTrue(Markdown.looksLikeMarkdown("- bullet"))
        assertTrue(Markdown.looksLikeMarkdown("1. numbered"))
        assertFalse(Markdown.looksLikeMarkdown("plain text"))
        assertFalse(Markdown.looksLikeMarkdown("2 * 3 = 6"))
        assertFalse(Markdown.looksLikeMarkdown(""))
    }

    @Test
    fun markdownInlineToSpans() {
        val (clean, spans) = Markdown.inlineToSpans("**bold** and *it* and ~~gone~~")
        assertEquals("bold and it and gone", clean)
        assertTrue(spans.contains(StyleRange(0, 4, InlineStyles.BOLD)))
        assertTrue(spans.contains(StyleRange(9, 11, InlineStyles.ITALIC)))
        assertTrue(spans.contains(StyleRange(16, 20, InlineStyles.STRIKE)))
        // nested marker inside bold: bold span still covers the whole run
        val (c2, s2) = Markdown.inlineToSpans("**a *b* c**")
        assertEquals("a b c", c2)
        assertTrue(s2.contains(StyleRange(0, 5, InlineStyles.BOLD)))
        assertTrue(s2.contains(StyleRange(2, 3, InlineStyles.ITALIC)))
        // no markers: unchanged, no spans
        val (c3, s3) = Markdown.inlineToSpans("plain")
        assertEquals("plain", c3)
        assertTrue(s3.isEmpty())
    }

    @Test
    fun markdownParseForPaste() {
        val blocks = Markdown.parseForPaste("# Heading\n\npara **bold**\n\n- [ ] a\n- [x] b\n\n1. one\n2. two")
        assertEquals(4, blocks.size)
        val h = blocks[0] as Block.Text
        assertEquals("Heading", h.text)
        assertEquals(1, h.heading)
        val p = blocks[1] as Block.Text
        assertEquals("para bold", p.text)
        assertTrue(p.spans.contains(StyleRange(5, 9, InlineStyles.BOLD)))
        val cl = blocks[2] as Block.Checklist
        assertEquals(2, cl.items.size)
        assertFalse(cl.items[0].done)
        assertTrue(cl.items[1].done)
        val num = blocks[3] as Block.Checklist
        assertEquals(Block.Checklist.KIND_NUMBER, num.kind)
        assertEquals("two", num.items[1].text)
        // markers inside checklist items are stripped (items carry no spans)
        val b2 = Markdown.parseForPaste("- **bold** item")
        assertEquals("bold item", (b2[0] as Block.Checklist).items[0].text)
        // single plain line: one text block, no spans
        val b3 = Markdown.parseForPaste("just a line")
        assertEquals(1, b3.size)
        assertEquals("just a line", (b3[0] as Block.Text).text)
    }

    @Test
    fun spansToMarkdownInlineStyles() {
        val spans = listOf(
            StyleRange(0, 2, "b"), StyleRange(2, 4, "i"),
            StyleRange(4, 6, "s"), StyleRange(6, 8, "u"),
            StyleRange(8, 10, "b"), StyleRange(8, 10, "i"),
        )
        assertEquals("**ab***cd*~~ef~~<u>gh</u>***ij***", Markdown.spansToMarkdown("abcdefghij", spans))
    }

    @Test
    fun inlineToSpansAllRules() {
        val (clean, spans) = Markdown.inlineToSpans("***bi*** __bb__ ~~ss~~ <u>uu</u> *ii*")
        assertEquals("bi bb ss uu ii", clean)
        fun has(k: String, s: Int, e: Int) = spans.any { it.kind == k && it.start == s && it.end == e }
        assertTrue(has("b", 0, 2)); assertTrue(has("i", 0, 2))
        assertTrue(has("b", 3, 5)); assertTrue(has("s", 6, 8))
        assertTrue(has("u", 9, 11)); assertTrue(has("i", 12, 14))
    }

    @Test
    fun normalizeClampsAndMerges() {
        val spans = mutableListOf(
            StyleRange(0, 5, "b"), StyleRange(3, 8, "b"),
            StyleRange(20, 30, "b"), StyleRange(2, 2, "i"),
            StyleRange(-3, 4, "s"),
        )
        InlineStyles.normalize(spans, 10)
        assertEquals(listOf(StyleRange(0, 8, "b"), StyleRange(0, 4, "s")), spans)
    }

    // ---------- v43: undo manager ----------

    @Test
    fun undoPushDedupAndNoDoublePush() {
        val u = UndoManager()
        u.push("t" to "v1")
        u.push("t" to "v1") // a duplicate of the top snapshot is ignored
        assertEquals("t" to "v1", u.undo("t" to "v2"))
        assertFalse(u.canUndo()) // the duplicate was not stacked
        assertEquals("t" to "v2", u.redo("t" to "v1"))
        assertEquals("t" to "v1", u.undo("t" to "v2"))
        assertFalse(u.canUndo()) // redo recorded exactly one undo state
    }

    @Test
    fun undoSkipsDuplicateOfCurrent() {
        val u = UndoManager()
        u.push("t" to "v1")
        u.push("t" to "v2")
        assertEquals("t" to "v1", u.undo("t" to "v2")) // top == current: restore the previous one
    }
}
