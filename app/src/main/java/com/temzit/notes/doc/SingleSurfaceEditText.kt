package com.temzit.notes.doc

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.appcompat.widget.AppCompatEditText
import com.temzit.notes.Block
import com.temzit.notes.LinkSpans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The single-surface editor: the whole note body is ONE editable text, so the
 * framework's own selection (native handles, native action mode) works across
 * headings, paragraphs, lists and attachments with zero custom selection
 * code. Styling is drawn by the doc spans (see DocSpans/DocRender); the
 * saved block model is unchanged (DocConverter both ways).
 */
class SingleSurfaceEditText @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = androidx.appcompat.R.attr.editTextStyle
) : AppCompatEditText(context, attrs, defStyle) {

    /** Taps on inline content; wired by the hosting activity (stage 4/5). */
    var onImageTap: ((ImageAttachSpan) -> Unit)? = null
    var onAudioTap: ((AudioAttachSpan) -> Unit)? = null
    /** Any checkbox toggle or content-affecting change from a tap. */
    var onToggled: (() -> Unit)? = null
    /** Enter emptied a list item and left the list (host may focus the title
     *  on task notes, like the block editor did). */
    var onExitedEmptyItem: (() -> Unit)? = null
    /** Fired after any content change (host: snapshots, meta, save). */
    var onContentChanged: (() -> Unit)? = null

    /** Paste hooks (same contract as the block editor's PasteEditText): the
     *  committed text is null on the context-menu path; return true when the
     *  host handled it. Images arrive through onPasteUri. */
    var onPasteText: ((committed: String?) -> Boolean)? = null
    var onPasteUri: ((uri: android.net.Uri) -> Boolean)? = null

    private val bitmapLoader: (String) -> Unit = { path -> loadBitmap(path) }
    private val peaksLoader: (String) -> Unit = { path -> loadPeaks(path) }
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var theme = 0
    private var applying = false

    init {
        // whole-note multiline, vertical growth, per-paragraph first-strong
        // direction: Arabic paragraphs go RTL, English ones LTR, empty ones
        // follow the UI language - the same rule the block editor used.
        setSingleLine(false)
        maxLines = Int.MAX_VALUE
        setHorizontallyScrolling(false)
        textDirection = TEXT_DIRECTION_FIRST_STRONG
        gravity = android.view.Gravity.TOP or android.view.Gravity.START
        DocRender.onBitmapNeeded = bitmapLoader
        DocRender.onPeaksNeeded = peaksLoader
        setLineSpacing(0f, DocRender.lineSpacingMult)

        addTextChangedListener(object : android.text.TextWatcher {
            private var nlPos = -1
            private var spPos = -1
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {
                nlPos = if (c == 1 && s != null && a < s.length && s[a] == '\n') a else -1
                spPos = if (b == 0 && c == 1 && s != null && a < s.length && s[a] == ' ') a else -1
            }
            override fun afterTextChanged(s: android.text.Editable?) {
                if (applying || s == null) return
                val sp = spPos; spPos = -1
                val p = nlPos; nlPos = -1
                applying = true
                try {
                    if (sp >= 0) {
                        DocEditing.applyListPrefix(s, sp)
                    } else if (p >= 0) {
                        val o = DocEditing.onNewlineInserted(s, p)
                        if (o.cursor != selectionStart || o.cursor != selectionEnd) {
                            setSelection(o.cursor.coerceIn(0, s.length))
                        }
                        if (o.exitedEmptyItem) onExitedEmptyItem?.invoke()
                    }
                    DocEditing.ensureTerminator(s)
                    renumberLists()
                    ensureGapSpan(s)
                } finally {
                    applying = false
                }
                onContentChanged?.invoke()
            }
        })
    }

    /** Backspace with the cursor at a line start: list/styled-line rules first
     *  (soft keyboards use deleteSurroundingText - no key event). Returns true
     *  when a rule consumed it. */
    internal fun backspaceAtLineStart(): Boolean {
        val t = text ?: return false
        if (selectionStart != selectionEnd) return false
        val r = DocEditing.onBackspaceAtLineStart(t, selectionStart)
        if (r < 0) return false
        setSelection(r.coerceIn(0, t.length))
        return true
    }

    /** Host edit: runs [block] on the document with the typing rules (Enter,
     *  list prefix) suspended, so programmatic inserts are not re-interpreted.
     *  The block may return the new caret offset. */
    fun edit(block: (android.text.Editable) -> Int?) {
        val t = text ?: return
        val was = applying
        applying = true
        var caret: Int? = null
        try {
            caret = block(t)
            DocEditing.ensureTerminator(t)
            renumberLists()
            ensureGapSpan(t)
        } finally {
            applying = was
        }
        caret?.let { setSelection(it.coerceIn(0, t.length)) }
        invalidate()
        onContentChanged?.invoke()
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            if (onPasteText?.invoke(null) == true) return true
        }
        return super.onTextContextMenuItem(id)
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_DEL && selectionStart == selectionEnd && backspaceAtLineStart()) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : android.view.inputmethod.InputConnectionWrapper(base, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // a multi-line commit MIGHT be a paste; the host decides without
                // reading the clipboard
                if (text != null && text.length > 1 && onPasteText?.invoke(text.toString()) == true) return true
                return super.commitText(text, newCursorPosition)
            }
            override fun commitContent(info: android.view.inputmethod.InputContentInfo, flags: Int, opts: android.os.Bundle?): Boolean {
                val cb = onPasteUri
                if (cb != null) {
                    var granted = false
                    try { info.requestPermission(); granted = true } catch (_: Exception) {}
                    try { if (cb.invoke(info.contentUri)) return true }
                    finally { if (granted) try { info.releasePermission() } catch (_: Exception) {} }
                }
                return super.commitContent(info, flags, opts)
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0 && afterLength == 0 && selectionStart == selectionEnd && backspaceAtLineStart()) return true
                return super.deleteSurroundingText(beforeLength, afterLength)
            }
            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0 && afterLength == 0 && selectionStart == selectionEnd && backspaceAtLineStart()) return true
                return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
            }
        }
    }

    /** Task notes: a checked item sinks below the unchecked ones (and back up
     *  when unchecked). Set by the host for TYPE_TASK notes. */
    var moveCheckedToBottom: Boolean = false

    /** Checkbox tap on the line starting at [lineStart]: flip its state; on
     *  task notes the item then moves so completed items sit at the bottom. */
    internal fun toggleCheck(sp: ListSpan, lineStart: Int) {
        sp.done = !sp.done
        if (moveCheckedToBottom) {
            edit { doc -> DocEditing.sinkCheckedLine(doc, lineStart) }
        } else {
            redrawSpan(sp)
        }
        onToggled?.invoke()
    }

    /** (Re)bind all render metrics from settings + note theme. */
    fun bindRender(noteTheme: Int) {
        theme = noteTheme
        DocRender.bind(context, theme)
        setTextColor(DocRender.textPrimary)
        setHintTextColor(DocRender.textFaint)
        // text weight: the font's own face plus the extra stroke the setting needs
        paint.strokeWidth = DocRender.weightStrokePx
        paint.style = if (DocRender.weightStrokePx > 0f) android.graphics.Paint.Style.FILL_AND_STROKE
            else android.graphics.Paint.Style.FILL
        if (DocRender.contentWidthPx == 0 && width > 0) {
            DocRender.contentWidthPx = width - paddingLeft - paddingRight
        }
    }

    /** Load blocks into the one editable surface. */
    fun setBlocks(blocks: List<Block>) {
        // suspend the typing rules: a one-line document whose whole content is
        // the terminator newline looks exactly like "Enter pressed on an empty
        // item" to the watcher, which would strip a freshly loaded empty list
        // item (the new-task page lost its checkbox this way)
        val was = applying
        applying = true
        try { setText(DocConverter.toDoc(blocks), BufferType.SPANNABLE) } finally { applying = was }
        text?.let { LinkSpans.apply(it) }
        renumberLists()
        text?.let { ensureGapSpan(it) }
        if (isAttachedToWindow) preloadMedia()
    }

    /** Keep exactly one whole-document ParaGapSpan (the space after blocks). */
    internal fun ensureGapSpan(t: android.text.Editable) {
        val have = t.getSpans(0, t.length, ParaGapSpan::class.java)
        if (have.size == 1 && t.getSpanStart(have[0]) == 0 && t.getSpanEnd(have[0]) == t.length) return
        have.forEach { t.removeSpan(it) }
        t.setSpan(ParaGapSpan(), 0, t.length, android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }

    /** Current content as blocks (saved format unchanged). */
    fun toBlocks(): MutableList<Block> =
        text?.let { DocConverter.toBlocks(it) } ?: mutableListOf()

    /** Assign 1-based numbers to KIND_NUMBER list lines. Also sweeps
     *  zero-length list spans: deleting a row (any path) can shrink its span
     *  to nothing, and the leftover sticks to the next line's start and
     *  draws a ghost checkbox there. */
    fun renumberLists() {
        val t = text ?: return
        t.getSpans(0, t.length, ListSpan::class.java)
            .filter { t.getSpanStart(it) == t.getSpanEnd(it) }
            .forEach { t.removeSpan(it) }
        val s = t.toString()
        var lineStart = 0
        var run = 0 // consecutive KIND_NUMBER lines so far
        while (lineStart <= s.length) {
            var nl = s.indexOf('\n', lineStart)
            if (nl < 0) nl = s.length
            val queryEnd = if (nl < s.length) nl + 1 else s.length
            val sp = t.getSpans(lineStart, queryEnd, ListSpan::class.java).firstOrNull()
            if (sp != null && sp.kind == Block.Checklist.KIND_NUMBER) {
                run += 1
                sp.number = run
            } else {
                run = 0
            }
            if (nl >= s.length) break
            lineStart = nl + 1
        }
    }

    /** Force the framework to re-record this span's text block. TextView keeps
     *  hardware display lists of text blocks and a plain invalidate() does NOT
     *  re-record them, so a span whose drawing changes (image decoded, audio
     *  progress, checkbox) must be removed and re-added: a span change is what
     *  marks that block dirty (TextView.spanChange). */
    fun redrawSpan(span: Any) {
        val t = text ?: return
        val st = t.getSpanStart(span)
        if (st < 0) return
        val en = t.getSpanEnd(span)
        val fl = t.getSpanFlags(span)
        val was = applying
        applying = true
        try { t.removeSpan(span); t.setSpan(span, st, en, fl) }
        catch (_: RuntimeException) { // e.g. a view that is not attached yet: plain invalidate is all that is possible
            try { if (t.getSpanStart(span) < 0) t.setSpan(span, st, en, fl) } catch (_: RuntimeException) {}
        } finally { applying = was }
        invalidate()
    }

    /** Redraw every image/audio row of [path] (decode finished, playback tick). */
    fun redrawAttachments(path: String) {
        val t = text ?: return
        t.getSpans(0, t.length, ImageAttachSpan::class.java).filter { it.path == path }.forEach { redrawSpan(it) }
        t.getSpans(0, t.length, AudioAttachSpan::class.java).filter { it.path == path }.forEach { redrawSpan(it) }
    }

    private val inFlight = java.util.Collections.synchronizedSet(HashSet<String>())
    private val failures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun loadBitmap(path: String) {
        if (DocRender.bitmap(path) != null) return
        if ((failures[path] ?: 0) >= 3) return
        if (!inFlight.add(path)) return // one decode per image, not one per draw
        io.launch {
            var bmp: android.graphics.Bitmap? = null
            try { bmp = DocRender.decodeBlocking(context, path) } catch (_: Throwable) {}
            if (bmp != null) DocRender.putBitmap(path, bmp)
            else failures[path] = (failures[path] ?: 0) + 1
            inFlight.remove(path)
            withContext(Dispatchers.Main) { redrawAttachments(path) }
        }
    }

    private val peaksInFlight = java.util.Collections.synchronizedSet(HashSet<String>())

    private fun loadPeaks(path: String) {
        if (DocRender.peaksFor(path) != null) return
        if (!peaksInFlight.add(path)) return
        io.launch {
            val f = com.temzit.notes.MediaFiles.file(context, path)
            val p = if (f.exists()) AudioWave.compute(f.absolutePath) else null
            // a clip that cannot be decoded keeps flat bars (empty marker is not stored)
            if (p != null) {
                DocRender.putPeaks(path, p)
                withContext(Dispatchers.Main) { redrawAttachments(path) }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        DocRender.onBitmapNeeded = bitmapLoader
        DocRender.onPeaksNeeded = peaksLoader
        preloadMedia()
    }

    /** Start decoding every image of the note now instead of waiting for a draw. */
    private fun preloadMedia() {
        val t = text ?: return
        t.getSpans(0, t.length, ImageAttachSpan::class.java).forEach { loadBitmap(it.path) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // attachment rows are sized from the content width, which must be right
        // BEFORE the text layout is built, or images get a 1px-wide first layout
        val w = android.view.View.MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        if (w > 0 && DocRender.contentWidthPx != w) DocRender.contentWidthPx = w
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cw = w - paddingLeft - paddingRight
        if (cw > 0) DocRender.contentWidthPx = cw
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        // only clear our own hooks (a newer view may already have registered)
        if (DocRender.onBitmapNeeded === bitmapLoader) DocRender.onBitmapNeeded = null
        if (DocRender.onPeaksNeeded === peaksLoader) DocRender.onPeaksNeeded = null
    }

    /** Attachment span under the touch, by line geometry (the whole row counts). */
    private fun attachmentAt(event: MotionEvent): Any? {
        val layout = layout ?: return null
        val t = text ?: return null
        val y = (event.y - totalPaddingTop + scrollY).toInt()
        if (y < 0 || y > layout.height) return null
        val line = layout.getLineForVertical(y)
        val pos = layout.getLineStart(line)
        if (pos >= t.length || t[pos] != DocConverter.ATTACH) return null
        return t.getSpans(pos, pos + 1, ImageAttachSpan::class.java).firstOrNull()
            ?: t.getSpans(pos, pos + 1, AudioAttachSpan::class.java).firstOrNull()
    }

    private var pendingAttach: Any? = null

    override fun onTouchEvent(event: MotionEvent): Boolean {
        // An attachment row is a button: the whole gesture is ours, so the text
        // view never takes focus, shows the keyboard or starts a selection.
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pendingAttach = if (isEnabled && !hasSelection()) attachmentAt(event) else null
                if (pendingAttach != null) return true
            }
            MotionEvent.ACTION_MOVE -> if (pendingAttach != null) return true
            MotionEvent.ACTION_CANCEL -> if (pendingAttach != null) { pendingAttach = null; return true }
            MotionEvent.ACTION_UP -> {
                val p = pendingAttach
                pendingAttach = null
                if (p != null) {
                    if (attachmentAt(event) === p) {
                        when (p) {
                            is ImageAttachSpan -> onImageTap?.invoke(p)
                            is AudioAttachSpan -> onAudioTap?.invoke(p)
                        }
                    }
                    return true
                }
            }
        }
        if (event.actionMasked == MotionEvent.ACTION_UP && isEnabled && !hasSelection()) {
            val layout = layout
            val t = text
            if (layout != null && t != null) {
                // checkbox tap: inside the leading margin of a KIND_CHECK line
                val line = layout.getLineForVertical((event.y - totalPaddingTop + scrollY).toInt().coerceAtLeast(0))
                val lineStart = layout.getLineStart(line)
                val sp = t.getSpans(lineStart, lineStart + 1, ListSpan::class.java)
                    .firstOrNull { it.kind == Block.Checklist.KIND_CHECK }
                if (sp != null) {
                    val rtl = layout.getParagraphDirection(line) == android.text.Layout.DIR_RIGHT_TO_LEFT
                    val inMargin = if (rtl) event.x >= layout.getLineRight(line)
                    else event.x <= layout.getLineLeft(line)
                    if (inMargin) {
                        toggleCheck(sp, lineStart)
                        return true
                    }
                }
            }
        }
        return super.onTouchEvent(event)
    }
}
