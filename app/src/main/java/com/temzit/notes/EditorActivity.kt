package com.temzit.notes

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.inputmethod.InputMethodManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class EditorActivity : BaseActivity() {
    override val contentMaxDp = 720


    internal lateinit var note: Note
    internal lateinit var blocksContainer: LinearLayout
    /** selection across blocks (Select All, extend by handles) */
    internal val cross by lazy { CrossSelection(this) }
    private lateinit var editTitle: EditText
    private lateinit var metaChars: TextView
    private lateinit var metaDate: TextView
    private lateinit var recordingBar: TextView

    private val MENU_IMAGE_DELETE = 100
    private val undoMgr = UndoManager()
    private val renderer by lazy { BlockRenderer(this) }
    internal var restoring = false
    private val handler = Handler(Looper.getMainLooper())
    private var snapshotRunnable: Runnable? = null

    internal var focusedText: Pair<EditText, Block.Text>? = null
    internal var focusedList: Triple<EditText, Block.Checklist, Int>? = null
    internal var pendingFocusBlock = -1
    internal var pendingFocusItem = -1 // -2 means the text block itself
    internal var pendingSel = -1
    private var lastEnterAt = 0L
    private var lastAppearanceKey =""
    private val audio by lazy { AudioController(this) }
    private var categories: List<Pair<Long, String>> = emptyList()

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val name = withContext(Dispatchers.IO) { MediaFiles.import(this@EditorActivity, uri) }
                if (name != null) {
                    snapshotNow()
                    insertBlock(Block.Image(name))
                    updateMeta()
                    scheduleSnapshot()
                }
            }
        }
    }

    private val drawResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val path = res.data?.getStringExtra("path")
        if (res.resultCode == RESULT_OK && path != null) {
            snapshotNow()
            insertBlock(Block.Image(path, drawing = true))
            updateMeta()
            scheduleSnapshot()
        }
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else Toast.makeText(this, R.string.mic_permission, Toast.LENGTH_LONG).show()
    }

    private val exportTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) { Markdown.export(this@EditorActivity, listOf(note), uri) }
                Toast.makeText(this@EditorActivity, if (ok) R.string.export_done else R.string.cancel, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor)

        blocksContainer = findViewById(R.id.blocksContainer)
        editTitle = findViewById(R.id.editTitle)
        editTitle.highlightColor = Accent.highlight(this)
        metaChars = findViewById(R.id.metaChars)
        metaDate = findViewById(R.id.metaDate)
        recordingBar = findViewById(R.id.recordingBar)

        val id = intent.getLongExtra("note_id", 0L)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                Db.get(this@EditorActivity).noteById(id)
                    ?: Db.get(this@EditorActivity).categories().let { cats ->
                        categories = cats; null
                    }
            }
            note = loaded ?: Note()
            if (note.blocks.size > 1) {
                val lastIdx = note.blocks.size - 1
                note.blocks = note.blocks.filterIndexed { i, b ->
                    !(b is Block.Text && b.text.isBlank() && i != lastIdx)
                }.toMutableList()
            }
            if (note.blocks.isEmpty()) note.blocks.add(Block.Text(""))
            withContext(Dispatchers.IO) { categories = Db.get(this@EditorActivity).categories() }

            if (note.type == Note.TYPE_TASK) {
                findViewById<View>(R.id.toolbar).visibility = View.GONE
                findViewById<View>(R.id.toolbarDivider).visibility = View.GONE
                // tasks: a plain delete icon replaces the 3-dot overflow menu
                findViewById<View>(R.id.btnMore).visibility = View.GONE
                findViewById<View>(R.id.btnDeleteTask).visibility = View.VISIBLE
            }
            applyTheme()
            restoring = true
            editTitle.textSize = FontScale.cardTitle(this@EditorActivity) + 2f
            editTitle.typeface = FontScale.typeface(this@EditorActivity) ?: Typeface.DEFAULT
            editTitle.setText(note.title)
            rebuildBlocks()
            restoring = false
            undoMgr.push(currentSnap())
            updateMeta()
            // a freshly created note/task drops straight into typing:
            // cursor in the body (or first item) with the keyboard open
            if (intent.getBooleanExtra("is_new", false)) {
                blocksContainer.postDelayed({ focusBody() }, 200)
            }
        }

        // focus in the title: no body block is the toolbar target any more
        editTitle.setOnFocusChangeListener { _, has -> if (has) { focusedText = null; focusedList = null } }

        editTitle.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                // rotation / process restore can refire this before the note loads
                if (restoring || !::note.isInitialized) return
                val t = s?.toString() ?: ""
                val nl = t.indexOf('\n')
                if (nl >= 0) {
                    // MIUI commits Enter as a "\n" with no key event: strip it
                    // and drop the cursor into the first body line instead
                    restoring = true
                    s?.delete(nl, nl + 1)
                    restoring = false
                    note.title = editTitle.text.toString()
                    focusBody()
                    return
                }
                note.title = t
                updateMeta()
                scheduleSnapshot()
            }
        })

        editTitle.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) {
                focusBody()
                true
            } else false
        }
        // the IME action button (actionNext) arrives here, not as a key event
        editTitle.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT ||
                actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                focusBody()
                true
            } else false
        }

        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { saveAndFinish() }
        findViewById<ImageButton>(R.id.btnDone).setOnClickListener { saveAndFinish() }
        findViewById<ImageButton>(R.id.btnUndo).setOnClickListener { undo() }
        findViewById<ImageButton>(R.id.btnRedo).setOnClickListener { redo() }
        findViewById<ImageButton>(R.id.btnMore).setOnClickListener { showOverflow(it) }
        findViewById<ImageButton>(R.id.btnDeleteTask).setOnClickListener { confirmDelete() }
        findViewById<ImageButton>(R.id.btnTheme).setOnClickListener { toggleThemeStrip() }

        findViewById<ImageButton>(R.id.toolText).setOnClickListener { showHeadingMenu(it) }
        findViewById<ImageButton>(R.id.toolList).setOnClickListener { showListMenu(it) }
        findViewById<ImageButton>(R.id.toolStyle).setOnClickListener { showInlineMenu(it) }
        findViewById<ImageButton>(R.id.toolQuote).setOnClickListener { toggleQuote() }
        findViewById<ImageButton>(R.id.toolDraw).setOnClickListener {
            drawResult.launch(Intent(this, DrawingActivity::class.java))
        }
        findViewById<ImageButton>(R.id.toolImage).setOnClickListener { pickImage.launch("image/*") }
        findViewById<ImageButton>(R.id.toolMic).setOnClickListener { toggleRecording() }
        recordingBar.setOnClickListener { stopRecording() }
    }

    // ---------- blocks UI ----------

    private fun ensureTrailingText() {
        if (note.type == Note.TYPE_TASK) return
        // an empty text line always follows an image or audio block, so typing
        // can continue below it
        var i = 0
        while (i < note.blocks.size) {
            val b = note.blocks[i]
            if ((b is Block.Image || b is Block.Audio) &&
                (i == note.blocks.size - 1 || note.blocks[i + 1] !is Block.Text)) {
                note.blocks.add(i + 1, Block.Text(""))
            }
            i++
        }
        if (note.blocks.isEmpty() || note.blocks.last() !is Block.Text) {
            note.blocks.add(Block.Text(""))
        }
    }

    // ---------- paste ----------

    /** Paste into a text block: images from the clipboard are imported as image
     *  blocks; markdown-looking text is converted to formatted text/blocks.
     *  Returns true when the clipboard was handled. */
    /** Imports a clipboard/IME image URI as an image block. */
    internal fun handlePasteImage(uri: android.net.Uri): Boolean {
        val type = try { contentResolver.getType(uri) } catch (_: Exception) { null } ?: return false
        if (!type.startsWith("image/")) return false
        val name = MediaFiles.import(this, uri) ?: return false
        snapshotNow()
        // paste goes where the cursor is, not at the end of the note
        val ft = currentTextTarget()
        if (ft != null) {
            insertBlocksAtCursor(ft.first, ft.second, listOf(Block.Image(name)))
        } else {
            insertBlock(Block.Image(name))
        }
        updateMeta()
        scheduleSnapshot()
        return true
    }

    /** [committed]: the text the IME is about to insert (keyboard paste), or
     *  null when the call comes from the context-menu paste action. */
    internal fun handlePaste(et: EditText, b: Block.Text, committed: String?): Boolean {
        // Keyboard/IME commit path: NEVER touch the clipboard. Android 12+
        // shows a "pasted from the clipboard" toast on every read, and IMEs
        // fire multi-char commits for suggestions and glide typing, not just
        // pastes - that read was the toast he saw on opening a note. Only a
        // multi-line markdown-looking commit counts as a paste here (a
        // single-line keyboard-chip paste now inserts raw, by design).
        // The context-menu path below is the explicit paste: reading is fine.
        val text: String
        if (committed != null) {
            if (!committed.contains('\n')) return false
            text = committed
        } else {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = cm.primaryClip
            val item = if (clip != null && clip.itemCount > 0) clip.getItemAt(0) else null
            // clipboard image (context-menu path)
            item?.uri?.let { if (handlePasteImage(it)) return true }
            text = try { item?.coerceToText(this)?.toString() } catch (_: Exception) { null } ?: return false
        }
        if (!Markdown.looksLikeMarkdown(text)) return false
        val blocks = Markdown.parseForPaste(text)
        if (blocks.isEmpty()) return false
        snapshotNow()
        val singlePlain = blocks.size == 1 && blocks[0] is Block.Text &&
            !BlockOps.isStyled(blocks[0] as Block.Text)
        if (singlePlain) {
            // a single plain paragraph pastes inline, replacing any selection
            val tb = blocks[0] as Block.Text
            val spanned = renderer.buildStyled(tb)
            val a = minOf(et.selectionStart, et.selectionEnd).coerceIn(0, et.text.length)
            val z = maxOf(et.selectionStart, et.selectionEnd).coerceIn(0, et.text.length)
            et.text.replace(a, z, spanned)
            et.setSelection((a + spanned.length).coerceAtMost(et.text.length))
        } else {
            insertBlocksAtCursor(et, b, blocks)
        }
        updateMeta()
        scheduleSnapshot()
        return true
    }

    /** Splits the focused text block at the cursor and inserts several parsed
     *  blocks there (same split logic as insertBlock, generalized). */
    private fun insertBlocksAtCursor(et: EditText, block: Block.Text, newBlocks: List<Block>) {
        val bi = note.blocks.indexOf(block)
        if (bi < 0) {
            newBlocks.forEach { insertBlock(it) }
            return
        }
        val text = et.text.toString()
        val selA = minOf(et.selectionStart, et.selectionEnd).coerceIn(0, text.length)
        val selZ = maxOf(et.selectionStart, et.selectionEnd).coerceIn(0, text.length)
        val (beforeEnd, afterStart) = InlineStyles.splitEdges(text, selA, selZ)
        val mk = { t: String, a: Int, z: Int -> Block.Text(t, block.heading, block.bold, block.italic, block.strike, InlineStyles.slice(block.spans, a, z), block.quote) }
        val before = mk(text.substring(0, beforeEnd), 0, beforeEnd)
        val after = mk(text.substring(afterStart), afterStart, text.length)
        note.blocks.removeAt(bi)
        var at = bi
        if (before.text.isNotEmpty()) note.blocks.add(at++, before)
        newBlocks.forEach { note.blocks.add(at++, it) }
        val lastNew = at - 1
        if (after.text.isNotEmpty()) note.blocks.add(at, after)
        val lastBlock = newBlocks.last()
        when {
            lastBlock is Block.Text -> {
                pendingFocusBlock = lastNew
                pendingFocusItem = -2
                pendingSel = lastBlock.text.length
            }
            after.text.isNotEmpty() -> {
                pendingFocusBlock = at
                pendingFocusItem = -2
                pendingSel = 0
            }
        }
        rebuildBlocks()
    }

    /** Content signature of a block view: views whose signature is unchanged are
     *  reused as-is (no re-inflate, no image re-decode, no focus/scroll loss).
     *  Includes the first/last position flags that affect layout and hints. */
    private fun blockSig(index: Int, b: Block): String {
        val first = if (index == 0) "1" else "0"
        val last = if (index == note.blocks.size - 1) "1" else "0"
        return when (b) {
            is Block.Text -> "T$first$last|${FontScale.appearanceKey(this)}|${b.text}|${b.heading}|${b.bold}|${b.italic}|${b.strike}|${b.quote}|${b.spans}"
            is Block.Checklist -> "C$first$last|${b.kind}|" + b.items.joinToString(";") { "${it.text}=${it.done}" }
            is Block.Image -> "I$first$last|${b.path}|${b.drawing}|${b.size}"
            is Block.Audio -> "A$first$last|${b.path}|${b.durationMs}"
        }
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN && cross.active) cross.onTouchDown(ev.rawX, ev.rawY)
        return super.dispatchTouchEvent(ev)
    }

    internal fun rebuildBlocks() {
        if (cross.active) cross.end()
        ensureTrailingText()
        val box = blocksContainer
        val desired = note.blocks
        // A view is only reusable for the SAME block object: watchers and paste
        // callbacks capture the block at view-creation time, so reusing a view
        // for a different (equal-content) object made edits and toggles land on
        // an orphan that is no longer in note.blocks (the "sometimes the toggle
        // does nothing" bug). Key views by signature AND object identity.
        fun key(sig: String, b: Any?) = "$sig#${System.identityHashCode(b)}"
        var vi = 0
        desired.forEachIndexed { bi, b ->
            val sig = blockSig(bi, b)
            val existing = if (vi < box.childCount) box.getChildAt(vi) else null
            if (existing != null && existing.tag == sig && existing.getTag(R.id.tag_block) === b) {
                // unchanged block: keep its view exactly where it is
                vi++
                return@forEachIndexed
            }
            val later = HashSet<String>()
            for (j in bi + 1 until desired.size) later.add(key(blockSig(j, desired[j]), desired[j]))
            val v = renderer.makeBlockView(bi, b)
            v.tag = sig
            v.setTag(R.id.tag_block, b)
            val existingKey = existing?.let { key(it.tag as? String ?: "", it.getTag(R.id.tag_block)) }
            if (existing != null && existingKey !in later) {
                // stale view (removed or changed block): replace it in place
                box.removeViewAt(vi)
            }
            // otherwise the existing view belongs to a later block: insert before it
            box.addView(v, vi)
            vi++
        }
        while (box.childCount > desired.size) box.removeViewAt(box.childCount - 1)
        applyPendingFocus()
    }

    private fun focusBody() {
        if (note.type == Note.TYPE_TASK) {
            var idx = note.blocks.indexOfFirst { it is Block.Checklist }
            if (idx == -1) {
                note.blocks.add(Block.Checklist(mutableListOf(CheckItem("", false))))
                idx = note.blocks.size - 1
            }
            val cl = note.blocks[idx] as Block.Checklist
            if (cl.items.isEmpty() || cl.items.last().text.isNotBlank()) cl.items.add(CheckItem("", false))
            pendingFocusBlock = idx
            pendingFocusItem = cl.items.size - 1
            rebuildBlocks()
            return
        }
        var idx = note.blocks.indexOfFirst { it is Block.Text }
        if (idx == -1) {
            note.blocks.add(0, Block.Text(""))
            idx = 0
        }
        pendingFocusBlock = idx
        pendingFocusItem = -2
        rebuildBlocks()
    }

    private fun applyPendingFocus() {
        if (pendingFocusBlock < 0) return
        val v = blocksContainer.getChildAt(pendingFocusBlock)
        val target: EditText? = if (pendingFocusItem == -2) {
            v as? EditText
        } else {
            v?.findViewById<LinearLayout>(R.id.checkItems)
                ?.getChildAt(pendingFocusItem)
                ?.findViewById(R.id.editText)
        }
        pendingFocusBlock = -1
        pendingFocusItem = -1
        target?.let { et ->
            val sel = pendingSel
            pendingSel = -1
            // posted, not synchronous: on real devices, removing the previously
            // focused view schedules focus bookkeeping that can override a
            // requestFocus issued in the same pass; the post lands after it
            et.post {
                et.requestFocus()
                et.setSelection(if (sel in 0..et.text.length) sel else et.text.length)
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val key = FontScale.appearanceKey(this)
        if (lastAppearanceKey.isNotEmpty() && key != lastAppearanceKey) {
            editTitle.textSize = FontScale.cardTitle(this) + 2f
            editTitle.typeface = FontScale.typeface(this) ?: Typeface.DEFAULT
            rebuildBlocks()
        }
        lastAppearanceKey = key
    }

    private fun insertBlock(b: Block) {
        // Reuse the current paragraph: split the focused text block at the
        // cursor and place the block there, without adding blank lines around
        // it. Only ensureTrailingText() may add a trailing text block when the
        // inserted block ends up last.
        val ft = currentTextTarget()
        if (ft != null) {
            val (et, block) = ft
            val bi = note.blocks.indexOf(block)
            if (bi >= 0) {
                val text = et.text.toString()
                val sel = et.selectionStart.coerceIn(0, text.length)
                val (beforeEnd, afterStart) = InlineStyles.splitEdges(text, sel, sel)
                val mk = { t: String, a: Int, z: Int -> Block.Text(t, block.heading, block.bold, block.italic, block.strike, InlineStyles.slice(block.spans, a, z), block.quote) }
                val before = mk(text.substring(0, beforeEnd), 0, beforeEnd)
                val after = mk(text.substring(afterStart), afterStart, text.length)
                note.blocks.removeAt(bi)
                var at = bi
                if (before.text.isNotEmpty()) note.blocks.add(at++, before)
                note.blocks.add(at++, b)
                if (after.text.isNotEmpty()) note.blocks.add(at, after)
                if (before.text.isNotEmpty()) {
                    pendingFocusBlock = bi
                    pendingFocusItem = -2
                    pendingSel = before.text.length
                } else if (after.text.isNotEmpty()) {
                    pendingFocusBlock = bi + 1
                    pendingFocusItem = -2
                    pendingSel = 0
                }
                rebuildBlocks()
                return
            }
        }
        val fl = focusedList
        if (fl != null) {
            val bi = note.blocks.indexOf(fl.second)
            if (bi >= 0) {
                note.blocks.add(bi + 1, b)
                rebuildBlocks()
                return
            }
        }
        // fallback: insert before a trailing empty text block if present
        val last = note.blocks.lastOrNull()
        val idx = if (last is Block.Text && last.text.isBlank()) note.blocks.size - 1 else note.blocks.size
        note.blocks.add(idx, b)
        rebuildBlocks()
    }

    internal fun removeBlock(index: Int) {
        note.blocks.removeAt(index)
        rebuildBlocks()
        updateMeta()
        scheduleSnapshot()
    }

    private fun applyEditingOutcome(o: ListEditing.Outcome) {
        pendingFocusBlock = o.focusBlock
        pendingFocusItem = o.focusItem
        pendingSel = o.sel
    }

    internal fun enterOnCheckItem(b: Block.Checklist, ii: Int, caret: Int = -1): Boolean {
        // only swallow a true duplicate dispatch of the same press; two real
        // presses are always more than this apart
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastEnterAt < 40) return true
        lastEnterAt = now
        snapshotNow()
        val o = ListEditing.enterOnItem(note.blocks, note.type, b, ii, caret)
        applyEditingOutcome(o)
        rebuildBlocks()
        if (o.focusTitle) editTitle.requestFocus()
        scheduleSnapshot()
        updateMeta()
        return true
    }

    internal fun backspaceOnCheckItem(b: Block.Checklist, ii: Int) {
        val o = ListEditing.backspaceOnItem(note.blocks, note.type, b, ii)
        applyEditingOutcome(o)
        rebuildBlocks()
        scheduleSnapshot()
        updateMeta()
    }

    /** Backspace at the very start of a text block: delete it when empty, or merge
     *  it into the previous text block. Returns true when the event was consumed. */
    /** Uniform Enter for text blocks (BlockOps): every IME path ends here
     *  through the text watcher, so there is exactly one rule - Enter on an
     *  empty line exits the heading/quote style (empty lines removed), any
     *  other Enter stays a plain newline inside the block. */
    internal fun handleEnterOnText(b: Block.Text, p: Int) {
        val o = BlockOps.enterOnText(b, p)
        if (!o.structural) return
        val bi = note.blocks.indexOf(b)
        if (bi < 0) return
        snapshotNow()
        note.blocks.removeAt(bi)
        note.blocks.addAll(bi, o.pieces)
        pendingFocusBlock = bi + o.focusPiece
        pendingFocusItem = -2
        pendingSel = 0
        rebuildBlocks()
        scheduleSnapshot()
        updateMeta()
    }

    /** The text block that actions should target: the currently focused
     *  EditText resolved to its LIVE block object (the view's tag is rebound
     *  on every rebuild; the cached focusedText pair can go stale). */
    internal fun currentTextTarget(): Pair<EditText, Block.Text>? {
        if (::blocksContainer.isInitialized) {
            for (i in 0 until blocksContainer.childCount) {
                val et = blocksContainer.getChildAt(i) as? EditText ?: continue
                if (et.isFocused) {
                    val b = et.getTag(R.id.tag_block) as? Block.Text
                    if (b != null && note.blocks.contains(b)) return et to b
                }
            }
        }
        val ft = focusedText
        if (ft != null && note.blocks.contains(ft.second)) return ft
        return null
    }

    internal fun backspaceAtTextStart(index: Int, b: Block.Text): Boolean {
        // a styled block first turns back into a plain paragraph
        if (BlockOps.clearParagraphStyles(b)) {
            snapshotNow()
            rebuildBlocks()
            scheduleSnapshot()
            updateMeta()
            return true
        }
        if (index <= 0) return false
        val prev = note.blocks.getOrNull(index - 1) ?: return false
        if (b.text.isNotEmpty() && prev !is Block.Text) return false
        snapshotNow()
        val o = ListEditing.backspaceAtTextStart(note.blocks, index)
        applyEditingOutcome(o)
        rebuildBlocks()
        scheduleSnapshot()
        updateMeta()
        return true
    }

    internal fun showImageMenu(anchor: View, b: Block.Image) {
        val names = listOf(getString(R.string.size_large), getString(R.string.size_medium), getString(R.string.size_small))
        val items = names.mapIndexed { i, name -> PopupItem(name, b.size == i) } +
            PopupItem(getString(R.string.delete), red = true)
        smallPopup(anchor, items, centered = true) { i ->
            if (i in 0..2) {
                b.size = i
                snapshotNow()
                rebuildBlocks()
                scheduleSnapshot()
            } else {
                snapshotNow()
                val bi = note.blocks.indexOf(b)
                if (bi >= 0) removeBlock(bi)
            }
        }
    }


    // ---- per-note appearance themes ----

    private fun isNight() =
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun themeBgColor(t: Int): Int =
        ThemeColors.bgColor(this, t, ContextCompat.getColor(this, R.color.editor_bg))

    private fun applyTheme() {
        val root = findViewById<View>(R.id.editorRoot)
        val bg = themeBgColor(note.theme)
        root.setBackgroundColor(bg)
        findViewById<View>(R.id.toolbar).setBackgroundColor(bg)
        findViewById<View>(R.id.themeStrip).setBackgroundColor(bg)
        // title and hints follow the theme's text colors
        editTitle.setTextColor(if (note.theme == Themes.DEFAULT)
            ContextCompat.getColor(this, R.color.title_text) else ThemeColors.textPrimary(this, note.theme))
        editTitle.setHintTextColor(ThemeColors.textFaint(this, note.theme))
        // the status bar takes the theme color too (default theme keeps the app color)
        window.statusBarColor = if (note.theme != Themes.DEFAULT) bg
            else ContextCompat.getColor(this, R.color.window_bg)
        androidx.core.view.WindowInsetsControllerCompat(window, root)
            .isAppearanceLightStatusBars = !ThemeColors.isNight(this)
    }

    private fun toggleThemeStrip() {
        if (!::note.isInitialized) return
        val strip = findViewById<View>(R.id.themeStrip)
        if (strip.visibility == View.VISIBLE) {
            strip.visibility = View.GONE
            return
        }
        buildThemeStrip()
        strip.visibility = View.VISIBLE
    }

    private fun buildThemeStrip() {
        val row = findViewById<LinearLayout>(R.id.themeStripRow)
        row.removeAllViews()
        val accent = Accent.current(this)
        Themes.list.forEachIndexed { i, th ->
            val sw = android.widget.FrameLayout(this)
            val lp = LinearLayout.LayoutParams(dp(52f), dp(68f))
            lp.marginEnd = dp(10f)
            sw.layoutParams = lp
            val sel = note.theme == i
            val bgc = if (i == Themes.DEFAULT) ContextCompat.getColor(this, R.color.card_bg)
                else if (ThemeColors.isNight(this)) th.bgDark else th.bg
            val outline = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                if (sel) setStroke(dp(2.5f), accent)
            }
            val fill = GradientDrawable().apply {
                cornerRadius = dp(10f).toFloat()
                setColor(bgc)
                if (i == Themes.DEFAULT) setStroke(dp(1f), ContextCompat.getColor(this@EditorActivity, R.color.divider))
            }
            val d = android.graphics.drawable.LayerDrawable(arrayOf(outline, fill))
            d.setLayerInset(1, dp(4f), dp(4f), dp(4f), dp(4f))
            sw.background = d
            sw.setOnClickListener {
                note.theme = i
                applyTheme()
                // block text colors follow the theme
                rebuildBlocks()
                buildThemeStrip()
                saveSync()
            }
            row.addView(sw)
        }
    }

    private fun opt(base: String, active: Boolean) = if (active) "\u2713 $base" else base

    private data class PopupItem(val label: String, val active: Boolean = false, val red: Boolean = false)

    /** Small shared popup: white surface, slightly rounded corners, narrow.
     *  Non-focusable so the editor keeps focus and the keyboard stays open.
     *  [centered]: image menu shows in the middle of the screen; the format-bar
     *  menus open UPWARD above their anchor so the keyboard never covers them.
     *  Shown via anchor.post so the opening touch cannot dismiss it (v35). */
    private fun smallPopup(anchor: View, items: List<PopupItem>, centered: Boolean = false, dropDown: Boolean = false, onPick: (Int) -> Unit) {
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
        }
        val pw = android.widget.PopupWindow(
            col, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, true)
        items.forEachIndexed { i, item ->
            val tv = TextView(this).apply {
                text = opt(item.label, item.active)
                textSize = 15f
                setTextColor(ContextCompat.getColor(this@EditorActivity,
                    if (item.red) R.color.red_record else R.color.text_main))
                setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
                setOnClickListener {
                    pw.dismiss()
                    onPick(i)
                }
            }
            col.addView(tv)
        }
        pw.setBackgroundDrawable(ContextCompat.getDrawable(this, R.drawable.popup_bg))
        pw.elevation = 8 * d
        // non-focusable: the editor keeps focus and the soft keyboard stays open;
        // a focusable popup hid the keyboard, the relayout then dismissed it.
        // Touches still reach the items; background + outsideTouchable dismiss.
        pw.isFocusable = false
        pw.isTouchable = true
        pw.isOutsideTouchable = true
        pw.inputMethodMode = android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED
        anchor.post {
            if (centered) {
                pw.showAtLocation(anchor, android.view.Gravity.CENTER, 0, 0)
                return@post
            }
            // measure, then place fully above the anchor, clamped to the screen
            col.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            val pw2 = col.measuredWidth
            val ph = col.measuredHeight
            val loc = IntArray(2)
            anchor.getLocationOnScreen(loc)
            val screenW = resources.displayMetrics.widthPixels
            val margin = (8 * d).toInt()
            val x = (loc[0] + anchor.width / 2 - pw2 / 2).coerceIn(margin, (screenW - pw2 - margin).coerceAtLeast(margin))
            // dropDown: just under the anchor (top-corner overflow); default: above
            val y = if (dropDown) loc[1] + anchor.height + margin
                    else (loc[1] - ph - margin).coerceAtLeast(margin)
            pw.showAtLocation(anchor, android.view.Gravity.TOP or android.view.Gravity.LEFT, x, y)
        }
    }

    private fun showHeadingMenu(anchor: View) {
        val target = currentTextTarget()
        if (target == null) {
            Toast.makeText(this, R.string.hint_body, Toast.LENGTH_SHORT).show()
            return
        }
        val (et, block) = target
        val items = listOf(
            // عادي: strip every format from the selected text/paragraph
            PopupItem(getString(R.string.popup_normal), !BlockOps.isStyled(block) && block.spans.isEmpty()),
            PopupItem(getString(R.string.heading_1), block.heading == 1),
            PopupItem(getString(R.string.heading_2), block.heading == 2),
            PopupItem(getString(R.string.heading_3), block.heading == 3))
        smallPopup(anchor, items) { i ->
            // the popup keeps the keyboard open, so the text may have changed
            // since it opened: resolve the live target again
            val live = currentTextTarget() ?: (et to block)
            snapshotNow()
            if (i == 0) {
                clearParagraphFormatting(live.first, live.second)
            } else {
                applyStyleToParagraph(live.first, live.second) { b -> b.heading = if (b.heading == i) 0 else i }
            }
        }
    }

    /** عادي: the selected text (or the current paragraph) goes back to plain:
     *  no heading, quote, bold, italic, strike, or inline styles. */
    internal fun clearParagraphFormatting(et: EditText, block: Block.Text) =
        applyStyleToParagraph(et, block) { b ->
            b.heading = 0; b.quote = false; b.bold = false; b.italic = false; b.strike = false
            b.spans.clear()
        }

    private fun showListMenu(anchor: View) {
        val listTarget = focusedList?.takeIf { note.blocks.contains(it.second) }
        if (listTarget == null && currentTextTarget() == null) {
            Toast.makeText(this, R.string.hint_body, Toast.LENGTH_SHORT).show()
            return
        }
        val kind = listTarget?.second?.kind
        smallPopup(anchor, listOf(
            PopupItem(getString(R.string.list_bullet), kind == Block.Checklist.KIND_BULLET),
            PopupItem(getString(R.string.list_number), kind == Block.Checklist.KIND_NUMBER),
            PopupItem(getString(R.string.list_check), kind == Block.Checklist.KIND_CHECK))) { i ->
            toggleList(when (i) {
                0 -> Block.Checklist.KIND_BULLET
                1 -> Block.Checklist.KIND_NUMBER
                else -> Block.Checklist.KIND_CHECK
            })
        }
    }

    private fun showInlineMenu(anchor: View) {
        val target = currentTextTarget()
        if (target == null) {
            Toast.makeText(this, R.string.hint_body, Toast.LENGTH_SHORT).show()
            return
        }
        val (et, block) = target
        val text = et.text.toString()
        var start = et.selectionStart.coerceIn(0, text.length)
        var end = et.selectionEnd.coerceIn(0, text.length)
        if (start > end) { val t = start; start = end; end = t }
        if (start == end) {
            val w = InlineStyles.wordAround(text, start)
            start = w.first; end = w.second
        }
        val items = listOf(
            PopupItem(getString(R.string.style_bold), InlineStyles.covered(block.spans, InlineStyles.BOLD, start, end)),
            PopupItem(getString(R.string.style_italic), InlineStyles.covered(block.spans, InlineStyles.ITALIC, start, end)),
            PopupItem(getString(R.string.style_underline), InlineStyles.covered(block.spans, InlineStyles.UNDERLINE, start, end)),
            PopupItem(getString(R.string.style_strike), InlineStyles.covered(block.spans, InlineStyles.STRIKE, start, end)))
        smallPopup(anchor, items) { i ->
            if (end <= start) {
                Toast.makeText(this, R.string.select_text_first, Toast.LENGTH_SHORT).show()
                return@smallPopup
            }
            snapshotNow()
            val kind = when (i) {
                0 -> InlineStyles.BOLD
                1 -> InlineStyles.ITALIC
                2 -> InlineStyles.UNDERLINE
                else -> InlineStyles.STRIKE
            }
            InlineStyles.toggle(block.spans, kind, start, end)
            val selS = et.selectionStart.coerceIn(0, et.text.length)
            val selE = et.selectionEnd.coerceIn(0, et.text.length)
            et.setText(renderer.buildStyled(block))
            et.setSelection(minOf(selS, et.text.length), minOf(selE, et.text.length))
            scheduleSnapshot()
        }
    }

    /** "1. " / "- " typed at the start of line [lineStart] of [block]: that line
     *  becomes a one-item list of [kind] (the typed prefix is already removed). */
    internal fun convertLineToList(block: Block.Text, lineStart: Int, kind: Int) {
        val bi = note.blocks.indexOf(block)
        if (bi < 0) return
        snapshotNow()
        val pieces = BlockOps.convertToList(block, block.text, lineStart, lineStart, kind)
        note.blocks.removeAt(bi)
        note.blocks.addAll(bi, pieces)
        pendingFocusBlock = bi + pieces.indexOfFirst { it is Block.Checklist }
        pendingFocusItem = 0
        pendingSel = 0
        rebuildBlocks()
        scheduleSnapshot()
        updateMeta()
    }

    /** Toggle a paragraph-level list type. From a text block: the paragraph under
     *  the cursor becomes a one-item list. From a list of another kind: retype it.
     *  From a list of the same kind: convert the whole list back to plain text. */
    private fun toggleList(kind: Int) {
        val fc = focusedList
        if (fc != null) {
            val (_, cl, ii) = fc
            if (!note.blocks.contains(cl)) {
                // stale reference from before a rebuild: resolve again
                focusedList = null
            } else {
                snapshotNow()
                if (cl.kind == kind) {
                    val bi = note.blocks.indexOf(cl)
                    note.blocks.removeAt(bi)
                    note.blocks.add(bi, Block.Text(cl.items.joinToString("\n") { it.text }))
                    pendingFocusBlock = bi
                    pendingFocusItem = -2
                    pendingSel = 0
                } else {
                    cl.kind = kind
                    pendingFocusBlock = note.blocks.indexOf(cl)
                    pendingFocusItem = ii
                }
                rebuildBlocks()
                scheduleSnapshot()
                return
            }
        }
        val ft = currentTextTarget() ?: return
        val (et, block) = ft
        val bi = note.blocks.indexOf(block)
        if (bi < 0) return
        snapshotNow()
        // every selected line becomes an item; all text is preserved (BlockOps)
        val pieces = BlockOps.convertToList(block, et.text.toString(), et.selectionStart, et.selectionEnd, kind)
        note.blocks.removeAt(bi)
        note.blocks.addAll(bi, pieces)
        pendingFocusBlock = bi + pieces.indexOfFirst { it is Block.Checklist }
        pendingFocusItem = 0
        rebuildBlocks()
        scheduleSnapshot()
    }

    // Apply a style change only to the paragraph under the cursor, or to the
    // selected text: split the text block so the rest keeps its old style.
    /** Toggles quote formatting on the paragraph under the cursor (same
     *  per-paragraph mechanism as headings and bold). */
    private fun toggleQuote() {
        val ft = currentTextTarget()
        if (ft == null) {
            Toast.makeText(this, R.string.hint_body, Toast.LENGTH_SHORT).show()
            return
        }
        val (et, block) = ft
        snapshotNow()
        applyStyleToParagraph(et, block) { it.quote = !it.quote }
    }

    private fun applyStyleToParagraph(et: EditText, block: Block.Text, toggle: (Block.Text) -> Unit) {
        val text = et.text.toString()
        var start = et.selectionStart.coerceIn(0, text.length)
        var end = et.selectionEnd.coerceIn(0, text.length)
        if (start > end) { val t = start; start = end; end = t }
        if (start == end) {
            val nl = if (start == 0) -1 else text.lastIndexOf('\n', start - 1)
            start = if (nl < 0) 0 else nl + 1
            end = text.indexOf('\n', end).let { if (it < 0) text.length else it }
        }
        val bi = note.blocks.indexOf(block)
        if (bi < 0) return
        val mk = { t: String, a: Int, z: Int -> Block.Text(t, block.heading, block.bold, block.italic, block.strike, InlineStyles.slice(block.spans, a, z), block.quote) }
        val (beforeEnd, afterStart) = InlineStyles.splitEdges(text, start, end)
        val before = mk(text.substring(0, beforeEnd), 0, beforeEnd)
        val mid = mk(text.substring(start, end), start, end)
        val after = mk(text.substring(afterStart), afterStart, text.length)
        toggle(mid)
        val pieces = mutableListOf<Block.Text>()
        if (before.text.isNotEmpty()) pieces.add(before)
        pieces.add(mid)
        if (after.text.isNotEmpty()) pieces.add(after)
        note.blocks.removeAt(bi)
        note.blocks.addAll(bi, pieces)
        pendingFocusBlock = bi + pieces.indexOf(mid)
        pendingFocusItem = -2
        pendingSel = mid.text.length
        rebuildBlocks()
        scheduleSnapshot()
    }

    // ---------- overflow ----------

    private fun showOverflow(anchor: View) {
        if (!::note.isInitialized) return
        // same white/dark rounded popup as the format-bar menus, dropping DOWN
        // from the top-corner button
        smallPopup(anchor, listOf(
            PopupItem(getString(R.string.move_to_category)),
            PopupItem(getString(R.string.copy_note)),
            PopupItem(getString(R.string.export_note)),
            PopupItem(getString(R.string.delete), red = true)), dropDown = true) { i ->
            when (i) {
                0 -> showCategoryPicker()
                1 -> copyNote()
                2 -> { saveSync(); exportTree.launch(null) }
                3 -> confirmDelete()
            }
        }
    }

    private fun showCategoryPicker() {
        val names = mutableListOf(getString(R.string.chip_uncategorized))
        names.addAll(categories.map { it.second })
        val d = AlertDialog.Builder(this)
            .setTitle(R.string.move_to_category)
            .setItems(names.toTypedArray()) { _, which ->
                note.categoryId = if (which == 0) 0L else categories[which - 1].first
                saveSync()
            }
            .show()
        Accent.tintDialog(d)
    }

    private fun confirmDelete() {
        val d = AlertDialog.Builder(this)
            .setMessage(R.string.delete_note_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch(Dispatchers.IO) {
                    val db = Db.get(this@EditorActivity)
                    // delete from the editor = move to the bin, not gone for good
                    if (note.id != 0L) db.trashNote(note.id)
                    withContext(Dispatchers.Main) { finish() }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        Accent.tintDialog(d)
    }

    // ---------- audio ----------

    private fun toggleRecording() {
        if (audio.isRecording) { stopRecording(); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startRecording()
    }

    private fun startRecording() {
        if (audio.startRecording()) {
            recordingBar.visibility = View.VISIBLE
            findViewById<ImageButton>(R.id.toolMic).setColorFilter(ContextCompat.getColor(this, R.color.red_record))
        } else {
            recordingBar.visibility = View.GONE
            findViewById<ImageButton>(R.id.toolMic).clearColorFilter()
            Toast.makeText(this, R.string.record_error_start, Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopRecording() {
        if (!audio.isRecording) return
        recordingBar.visibility = View.GONE
        findViewById<ImageButton>(R.id.toolMic).clearColorFilter()
        val res = audio.stopRecording()
        if (res == null) {
            Toast.makeText(this, R.string.record_error_save, Toast.LENGTH_SHORT).show()
            return
        }
        snapshotNow()
        insertBlock(Block.Audio(res.first, res.second))
        updateMeta()
        scheduleSnapshot()
    }

    internal fun togglePlay(b: Block.Audio, btn: ImageButton) {
        if (audio.isPlaying) { audio.stopPlayer(); btn.setImageResource(R.drawable.ic_play); return }
        if (audio.play(b.path) { btn.setImageResource(R.drawable.ic_play) }) {
            btn.setImageResource(R.drawable.ic_pause)
        }
    }

    internal fun stopPlayer() {
        audio.stopPlayer()
    }

    // ---------- image ----------

    internal fun openImage(path: String) {
        try {
            val uri: Uri = FileProvider.getUriForFile(this, "com.temzit.notes.fileprovider", MediaFiles.file(this, path))
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(i)
        } catch (_: Exception) {}
    }

    // ---------- undo / redo ----------

    private fun currentSnap(): Pair<String, String> = note.title to note.blocksJson()

    internal fun snapshotNow() {
        if (restoring || !::note.isInitialized) return
        undoMgr.push(currentSnap())
    }

    internal fun scheduleSnapshot() {
        if (restoring) return
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { snapshotNow() }
        snapshotRunnable = r
        handler.postDelayed(r, 800)
    }

    private fun undo() {
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val s = undoMgr.undo(currentSnap()) ?: return
        restore(s)
    }

    private fun redo() {
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val s = undoMgr.redo(currentSnap()) ?: return
        restore(s)
    }

    private fun restore(s: Pair<String, String>) {
        restoring = true
        note.title = s.first
        note.blocks = Note.parseBlocks(s.second)
        editTitle.setText(note.title)
        rebuildBlocks()
        restoring = false
        updateMeta()
    }

    // ---------- meta & save ----------

    internal fun updateMeta() {
        if (!::note.isInitialized) return
        metaChars.text = "${note.charCount()} ${getString(R.string.chars_unit)}"
        metaDate.text = Fmt.editor(this, note.created)
    }

    /** The whole note as plain text: title, paragraphs, checklist items. */
    internal fun notePlainText(): String {
        val sb = StringBuilder()
        if (note.title.isNotBlank()) sb.append(note.title).append("\n\n")
        note.blocks.forEach { b ->
            when (b) {
                is Block.Text -> if (b.text.isNotBlank()) sb.append(b.text.trim()).append("\n\n")
                is Block.Checklist -> b.items.filter { it.text.isNotBlank() }
                    .forEach { sb.append(it.text).append('\n') }
                is Block.Image -> sb.append(getString(if (b.drawing) R.string.ph_drawing else R.string.ph_image)).append("\n\n")
                is Block.Audio -> sb.append(getString(R.string.ph_audio)).append("\n\n")
            }
        }
        return sb.toString().trim()
    }

    /** "نسخ الملاحظة": the whole note to the clipboard, with a flash toast. */
    private fun copyNote() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("note", notePlainText()))
        Toast.makeText(this, R.string.note_copied, Toast.LENGTH_SHORT).show()
    }

    private fun saveSync() {
        if (!::note.isInitialized) return
        NoteSaver.save(this, note)
    }

    private fun saveAndFinish() {
        saveSync()
        finish()
    }

    override fun onPause() {
        super.onPause()
        // finish and attach any in-progress recording instead of losing the mic
        if (audio.isRecording) stopRecording()
        stopPlayer()
        saveSync()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopPlayer()
        audio.releaseRecorder()
    }
}
