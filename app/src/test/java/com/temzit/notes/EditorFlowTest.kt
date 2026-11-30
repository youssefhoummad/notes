package com.temzit.notes

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * End-to-end editor flows under Robolectric: the REAL EditorActivity, real
 * views, real TextWatchers, and typing simulated through the same
 * InputConnection an IME uses (commitText / deleteSurroundingText /
 * performEditorAction / key events). Assertions are on block ORDER and on
 * where the cursor ends up.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorFlowTest {

    private lateinit var act: EditorActivity

    @Before
    fun setUp() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        ctx.deleteDatabase("notes3.db")
        val ctrl = Robolectric.buildActivity(EditorActivity::class.java, Intent(ctx, EditorActivity::class.java)).setup()
        act = ctrl.get()
        val deadline = System.currentTimeMillis() + 8000
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (try { act.note; true } catch (_: UninitializedPropertyAccessException) { false }) break
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    // ---------- helpers ----------

    private fun load(vararg blocks: Block) {
        act.note.blocks = blocks.toMutableList()
        act.restoring = true
        act.rebuildBlocks()
        act.restoring = false
    }

    private fun child(i: Int): View = act.blocksContainer.getChildAt(i)
    private fun textEt(i: Int) = child(i) as EditText
    private fun itemEt(bi: Int, ii: Int): EditText =
        child(bi).findViewById<LinearLayout>(R.id.checkItems).getChildAt(ii).findViewById(R.id.editText)

    private fun focus(et: EditText, sel: Int = et.text.length) {
        et.requestFocus()
        et.setSelection(sel)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun ic(et: EditText): InputConnection = et.onCreateInputConnection(EditorInfo())!!

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    /** Soft-keyboard Enter in a paragraph: the IME commits "\n". */
    private fun enterText(et: EditText) { ic(et).commitText("\n", 1); settle() }

    /** Soft-keyboard Enter in a list row (imeOptions actionDone). */
    private fun enterItem(et: EditText, gapMs: Long = 600) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(gapMs))
        ic(et).performEditorAction(EditorInfo.IME_ACTION_DONE); settle()
    }

    /** Soft-keyboard Backspace: most IMEs call deleteSurroundingText. */
    private fun backspaceIme(et: EditText) { ic(et).deleteSurroundingText(1, 0); settle() }

    /** Hardware / key-event style Backspace. */
    private fun backspaceKey(et: EditText) {
        et.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        et.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
        settle()
    }

    private fun esc(s: String) = s.replace("\n", "\\n")

    private fun shape(): String = act.note.blocks.joinToString("|") { b ->
        when (b) {
            is Block.Text -> "T(" + esc(b.text) + (if (b.heading > 0) ",h${b.heading}" else "") +
                (if (b.quote) ",q" else "") + ")"
            is Block.Checklist -> "L" + b.kind + "[" + b.items.joinToString(",") { esc(it.text) } + "]"
            is Block.Image -> "IMG"
            is Block.Audio -> "AUD"
        }
    }

    /** "T<blockIndex>@sel" or "L<blockIndex>.<item>@sel" for the focused field, or "none". */
    private fun cursor(): String {
        for (i in 0 until act.blocksContainer.childCount) {
            val v = child(i)
            if (v is EditText && v.isFocused) return "T$i@${v.selectionStart}"
            val items = v.findViewById<LinearLayout>(R.id.checkItems) ?: continue
            for (j in 0 until items.childCount) {
                val e = items.getChildAt(j).findViewById<EditText>(R.id.editText)
                if (e.isFocused) return "L$i.$j@${e.selectionStart}"
            }
        }
        return "none"
    }

    private fun call(name: String, vararg args: Any) {
        val m = EditorActivity::class.java.declaredMethods.first { it.name == name && it.parameterTypes.size == args.size }
        m.isAccessible = true
        m.invoke(act, *args)
        settle()
    }

    private val bullet = Block.Checklist.KIND_BULLET
    private val check = Block.Checklist.KIND_CHECK

    // ---------- reported bug 1: Enter twice in a list ----------

    @Test fun listDoubleEnterExitsBelowTheList() {
        load(Block.Text("intro"), Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", false)), bullet))
        focus(itemEt(1, 1))
        enterItem(itemEt(1, 1))
        assertEquals("T(intro)|L1[a,b,]|T()", shape()); assertEquals("L1.2@0", cursor())
        enterItem(itemEt(1, 2))
        assertEquals("T(intro)|L1[a,b]|T()", shape())
        assertEquals("T2@0", cursor())
    }

    @Test fun listDoubleEnterQuickSuccession() {
        // two real Enter presses 150 ms apart must both count
        load(Block.Checklist(mutableListOf(CheckItem("a", false)), bullet))
        focus(itemEt(0, 0))
        enterItem(itemEt(0, 0), 150)
        enterItem(itemEt(0, 1), 150)
        assertEquals("L1[a]|T()", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun listDoubleEnterOnlyListInNote() {
        load(Block.Checklist(mutableListOf(CheckItem("x", false), CheckItem("y", false)), check))
        focus(itemEt(0, 1))
        enterItem(itemEt(0, 1)); enterItem(itemEt(0, 2))
        assertEquals("L0[x,y]|T()", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun listExitFromMiddleSplitsListAndKeepsOrder() {
        load(Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("", false), CheckItem("c", false)), bullet), Block.Text("end"))
        focus(itemEt(0, 1))
        enterItem(itemEt(0, 1))
        assertEquals("L1[a]|T()|L1[c]|T(end)", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun listExitFromFirstItemGoesAbove() {
        load(Block.Checklist(mutableListOf(CheckItem("", false), CheckItem("b", false)), bullet), Block.Text("end"))
        focus(itemEt(0, 0))
        enterItem(itemEt(0, 0))
        assertEquals("T()|L1[b]|T(end)", shape())
        assertEquals("T0@0", cursor())
    }

    @Test fun enterInMiddleOfItemSplitsIt() {
        load(Block.Checklist(mutableListOf(CheckItem("abcd", false)), bullet))
        focus(itemEt(0, 0), 2)
        enterItem(itemEt(0, 0))
        assertEquals("L1[ab,cd]|T()", shape())
        assertEquals("L0.1@0", cursor())
    }

    @Test fun arabicListDoubleEnter() {
        load(Block.Text("مقدمة"), Block.Checklist(mutableListOf(CheckItem("حليب", false), CheckItem("خبز", false)), bullet))
        focus(itemEt(1, 1)); enterItem(itemEt(1, 1)); enterItem(itemEt(1, 2))
        assertEquals("T(مقدمة)|L1[حليب,خبز]|T()", shape())
        assertEquals("T2@0", cursor())
    }

    // ---------- reported bug 2: empty lines cannot be deleted ----------

    @Test fun backspaceImeOnEmptyParagraphAfterList() {
        load(Block.Checklist(mutableListOf(CheckItem("a", false)), bullet), Block.Text(""))
        focus(textEt(1), 0)
        backspaceIme(textEt(1))
        assertEquals("L1[a]|T()", shape())
        assertEquals("L0.0@1", cursor())
    }

    @Test fun backspaceImeOnEmptyParagraphBetweenTexts() {
        load(Block.Text("a"), Block.Text(""), Block.Text("b"))
        focus(textEt(1), 0)
        backspaceIme(textEt(1))
        assertEquals("T(a)|T(b)", shape())
        assertEquals("T0@1", cursor())
    }

    @Test fun backspaceKeyOnEmptyParagraphBetweenTexts() {
        load(Block.Text("a"), Block.Text(""), Block.Text("b"))
        focus(textEt(1), 0)
        backspaceKey(textEt(1))
        assertEquals("T(a)|T(b)", shape())
    }

    @Test fun backspaceImeOnEmptyListItemRemovesIt() {
        load(Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("", false)), bullet), Block.Text("z"))
        focus(itemEt(0, 1), 0)
        backspaceIme(itemEt(0, 1))
        assertEquals("L1[a]|T(z)", shape())
        assertEquals("L0.0@1", cursor())
    }

    @Test fun backspaceImeAtStartOfMiddleItemMergesIntoPreviousItemKeepingOrder() {
        load(Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", false), CheckItem("c", false)), bullet), Block.Text("z"))
        focus(itemEt(0, 1), 0)
        backspaceIme(itemEt(0, 1))
        assertEquals("L1[ab,c]|T(z)", shape())
        assertEquals("L0.0@1", cursor())
    }

    @Test fun backspaceImeAtStartOfFirstItemTurnsItIntoParagraphAbove() {
        load(Block.Text("x"), Block.Checklist(mutableListOf(CheckItem("a", false), CheckItem("b", false)), bullet))
        focus(itemEt(1, 0), 0)
        backspaceIme(itemEt(1, 0))
        assertEquals("T(x)|T(a)|L1[b]|T()", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun backspaceAtStartOfParagraphMergesIntoPrevious() {
        load(Block.Text("ab"), Block.Text("cd", heading = 1))
        // style first
        focus(textEt(1), 0); backspaceIme(textEt(1))
        assertEquals("T(ab)|T(cd)", shape())
        focus(textEt(1), 0); backspaceIme(textEt(1))
        assertEquals("T(abcd)", shape())
        assertEquals("T0@2", cursor())
    }

    // ---------- quote / heading exit ----------

    @Test fun quoteDoubleEnterExitsBelow() {
        load(Block.Text("abc", quote = true))
        focus(textEt(0))
        enterText(textEt(0))
        assertEquals("T(abc\\n,q)", shape())
        enterText(textEt(0))
        assertEquals("T(abc,q)|T()", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun quoteEnterBeforeNonEmptyLineDoesNotExit() {
        load(Block.Text("a\nb", quote = true))
        focus(textEt(0), 2)
        enterText(textEt(0))
        assertEquals("T(a\\n\\nb,q)", shape())
    }

    @Test fun quoteEnterOnEmptyMiddleLineExitsAndKeepsTail() {
        load(Block.Text("a\n\nb", quote = true))
        focus(textEt(0), 2)
        enterText(textEt(0))
        assertEquals("T(a,q)|T(b)", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun headingEnterAtEndDropsToNormalParagraph() {
        // v50: ONE Enter at the end of a heading already drops to a normal
        // paragraph below (headings no longer continue; quotes still need the
        // empty line, see quoteDoubleEnterExitsBelow)
        load(Block.Text("Title", heading = 2))
        focus(textEt(0)); enterText(textEt(0))
        assertEquals("T(Title,h2)|T()", shape())
        assertEquals("T1@0", cursor())
    }

    @Test fun headingEnterInMiddleKeepsHeading() {
        // Enter splitting a heading in the middle keeps the heading on both sides
        load(Block.Text("Title", heading = 2))
        focus(textEt(0), 3)
        enterText(textEt(0))
        assertEquals("T(Tit\\nle,h2)", shape())
    }

    @Test fun arabicQuoteExit() {
        load(Block.Text("اقتباس", quote = true))
        focus(textEt(0)); enterText(textEt(0)); enterText(textEt(0))
        assertEquals("T(اقتباس,q)|T()", shape())
    }

    @Test fun backspaceOnEmptyLineInsideQuoteJustDeletesNewline() {
        load(Block.Text("a\n", quote = true))
        focus(textEt(0)); backspaceIme(textEt(0))
        assertEquals("T(a,q)", shape())
    }

    // ---------- toggles ----------

    @Test fun quoteToggleOnMiddleLineAndBackKeepsOrderAndText() {
        load(Block.Text("a\nb\nc"))
        focus(textEt(0), 3)
        call("toggleQuote")
        assertEquals("T(a)|T(b,q)|T(c)", shape())
        // cursor must be in the quoted paragraph, which is the one toggled again
        call("toggleQuote")
        assertEquals("a,b,c", act.note.blocks.joinToString(",") { (it as Block.Text).text })
        assertTrue(act.note.blocks.none { (it as Block.Text).quote })
    }

    @Test fun listToggleOnMiddleLineAndBack() {
        load(Block.Text("a\nb\nc"))
        focus(textEt(0), 3)
        call("toggleList", bullet)
        assertEquals("T(a)|L1[b]|T(c)", shape())
        assertEquals("L1.0@1", cursor())
        call("toggleList", bullet)
        assertEquals("a|b|c", act.note.blocks.joinToString("|") { (it as Block.Text).text })
    }

    @Test fun listToggleRepeatedlyNeverLosesOrDuplicatesText() {
        load(Block.Text("one\ntwo\nthree"))
        focus(textEt(0), 5)
        repeat(6) { call("toggleList", if (it % 2 == 0) bullet else Block.Checklist.KIND_NUMBER) }
        val all = act.note.blocks.flatMap { b ->
            when (b) { is Block.Text -> b.text.split("\n"); is Block.Checklist -> b.items.map { it.text }; else -> emptyList() }
        }.filter { it.isNotEmpty() }
        assertEquals(listOf("one", "two", "three"), all)
    }

    @Test fun headingToggleThenTypeKeepsFocusAndStyle() {
        load(Block.Text("a\nb"))
        focus(textEt(0), 3)
        call("applyStyleToParagraph", textEt(0), act.note.blocks[0] as Block.Text, { b: Block.Text -> b.heading = 1 })
        assertEquals("T(a)|T(b,h1)", shape())
        assertEquals("T1@1", cursor())
    }

    // ---------- RTL ----------

    // ---------- markdown paste (v41 regression) ----------

    private fun setClipboard(text: String) {
        val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("md", text))
    }

    @Test fun markdownPasteContextMenuPath() {
        load(Block.Text(""))
        focus(textEt(0))
        setClipboard("# Title\n- one\n- two\n> quote")
        val handled = textEt(0).onTextContextMenuItem(android.R.id.paste)
        assertTrue(handled)
        assertEquals("T(Title,h1)|L1[one,two]|T(quote,q)", shape())
    }

    @Test fun markdownPasteKeyboardCommitPath() {
        load(Block.Text(""))
        focus(textEt(0))
        val md = "# Title\n- one\n- two"
        setClipboard(md)
        val handled = ic(textEt(0)).commitText(md, 1)
        settle()
        assertTrue(handled)
        assertEquals("T(Title,h1)|L1[one,two]", shape().replace("|T()",""))
    }
    @Test fun markdownPasteKeyboardCommitWithCrLfClipboard() {
        // clipboard holds \r\n line endings, keyboard commits \n: still a paste
        load(Block.Text(""))
        focus(textEt(0))
        setClipboard("- one\r\n- two\r\n")
        val handled = ic(textEt(0)).commitText("- one\n- two", 1)
        settle()
        assertTrue(handled)
        assertEquals("L1[one,two]|T()", shape())
    }

    @Test fun markdownPasteKeyboardCommitWithEmptyClipboard() {
        // clipboard read unavailable/empty: a multi-line markdown commit is a paste
        load(Block.Text(""))
        focus(textEt(0))
        val cm = act.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("empty", ""))
        val handled = ic(textEt(0)).commitText("## Head\n> line", 1)
        settle()
        assertTrue(handled)
        assertEquals("T(Head,h2)|T(line,q)", shape())
    }

    @Test fun singleLineKeyboardCommitNeverReadsClipboard() {
        // even when the committed text IS the clipboard content, the keyboard
        // path must not read it (Android 12+ toast): it inserts raw, by design
        load(Block.Text(""))
        focus(textEt(0))
        setClipboard("**bold**")
        val handled = ic(textEt(0)).commitText("**bold**", 1)
        settle()
        assertTrue(!handled || shape() == "T(**bold**)")
    }

    @Test fun singleLineSuggestionCommitIsNotTreatedAsPaste() {
        // a one-line commit that is not the clipboard must insert raw (suggestion)
        load(Block.Text(""))
        focus(textEt(0))
        setClipboard("something else entirely")
        val handled = ic(textEt(0)).commitText("**word**", 1)
        settle()
        assertTrue(!handled || shape() == "T(**word**)")
    }

    // ---------- v50: عادي clears all formatting ----------

    @Test fun normalOptionClearsAllFormatting() {
        val b = Block.Text("hello world", heading = 2, bold = true)
        b.quote = true
        b.spans.add(StyleRange(0, 5, "i"))
        load(b)
        val et = textEt(0)
        focus(et)
        et.setSelection(0, 11); settle()
        act.clearParagraphFormatting(et, act.note.blocks[0] as Block.Text)
        settle()
        val t = act.note.blocks.filterIsInstance<Block.Text>().single { it.text == "hello world" }
        assertEquals(0, t.heading)
        assertTrue(!t.bold && !t.italic && !t.strike && !t.quote)
        assertTrue(t.spans.isEmpty())
        assertEquals("T(hello world)", shape().replace("|T()",""))
    }

    // ---------- v42: new list on empty line must focus its first item ----------

    @Test fun listToggleOnEmptyLineFocusesFirstItem() {
        load(Block.Text(""))
        focus(textEt(0))
        call("toggleList", bullet)
        assertEquals("L1[]|T()", shape())
        assertEquals("L0.0@0", cursor())
    }

    @Test fun checkToggleOnEmptyLineFocusesFirstItem() {
        load(Block.Text(""))
        focus(textEt(0))
        call("toggleList", check)
        assertEquals("L0[]|T()", shape())
        assertEquals("L0.0@0", cursor())
    }

    @Test fun numberToggleOnEmptyLineFocusesFirstItem() {
        load(Block.Text(""))
        focus(textEt(0))
        call("toggleList", Block.Checklist.KIND_NUMBER)
        assertEquals("L2[]|T()", shape())
        assertEquals("L0.0@0", cursor())
    }

    // ---------- v42: link detection ----------

    private fun urlSpans(i: Int): Array<out android.text.style.URLSpan> {
        val t = textEt(i).text
        return t.getSpans(0, t.length, android.text.style.URLSpan::class.java)
    }

    @Test fun urlInTextGetsLinkSpanAndOpensBrowser() {
        load(Block.Text("see https://example.com/x now"))
        val spans = urlSpans(0)
        assertEquals(1, spans.size)
        assertEquals("https://example.com/x", spans[0].url)
        val et = textEt(0)
        assertEquals(4, et.text.getSpanStart(spans[0]))
        assertEquals(4 + "https://example.com/x".length, et.text.getSpanEnd(spans[0]))
        spans[0].onClick(et)
        val intent = shadowOf(act).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://example.com/x", intent.dataString)
    }

    @Test fun typedWwwUrlBecomesHttpLinkAndStoredDataUntouched() {
        load(Block.Text(""))
        focus(textEt(0))
        ic(textEt(0)).commitText("go to www.example.com please", 1)
        settle()
        val spans = urlSpans(0)
        assertEquals(1, spans.size)
        assertEquals("http://www.example.com", spans[0].url)
        // UI-only: nothing leaks into the stored block spans
        assertTrue((act.note.blocks[0] as Block.Text).spans.isEmpty())
        assertEquals("go to www.example.com please", (act.note.blocks[0] as Block.Text).text)
    }

    @Test fun partialWwwWithoutSecondDotIsNotLinked() {
        load(Block.Text("www.goo"))
        assertEquals(0, urlSpans(0).size)
    }

    @Test fun bareDomainWithoutSchemeIsNotLinked() {
        load(Block.Text("visit example.com today"))
        assertEquals(0, urlSpans(0).size)
    }

    @Test fun trailingPunctuationExcludedFromLink() {
        load(Block.Text("(https://a.co/b)."))
        val spans = urlSpans(0)
        assertEquals(1, spans.size)
        assertEquals("https://a.co/b", spans[0].url)
    }

    @Test fun linkSpanSurvivesReEdit() {
        load(Block.Text("see https://example.com now"))
        focus(textEt(0))
        // typing elsewhere re-runs detection without duplicating or losing the link
        textEt(0).text.insert(0, "well ")
        settle()
        val spans = urlSpans(0)
        assertEquals(1, spans.size)
        assertEquals("https://example.com", spans[0].url)
    }

    @Test fun arabicListRowIsRtlLaidOut() {
        load(Block.Checklist(mutableListOf(CheckItem("حليب", false)), bullet))
        val row = child(0).findViewById<LinearLayout>(R.id.checkItems).getChildAt(0)
        assertEquals(View.LAYOUT_DIRECTION_RTL, row.layoutDirection)
    }

    // ---------- v43: paste replaces the selection ----------

    @Test fun pasteSinglePlainParagraphReplacesSelection() {
        load(Block.Text("hello world"))
        val et = textEt(0)
        focus(et)
        et.setSelection(6, 11); settle()
        setClipboard("a__b") // markdown-looking ("__") but parses to one plain block
        val handled = act.handlePaste(et, act.note.blocks[0] as Block.Text, null)
        settle()
        assertTrue(handled)
        assertEquals("T(hello a__b)", shape())
        assertEquals(10, et.selectionStart)
    }

    @Test fun pasteBlocksReplaceSelection() {
        load(Block.Text("hello world"))
        val et = textEt(0)
        focus(et)
        et.setSelection(6, 11); settle()
        setClipboard("- one\n- two")
        val handled = act.handlePaste(et, act.note.blocks[0] as Block.Text, null)
        settle()
        assertTrue(handled)
        assertEquals("T(hello )|L1[one,two]", shape().replace("|T()", "")) // trailing auto paragraph
    }
}
