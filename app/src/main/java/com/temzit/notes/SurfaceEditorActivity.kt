package com.temzit.notes

import com.temzit.notes.doc.*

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
/**
 * The single-surface editor screen: the whole note body is ONE editable text
 * (SingleSurfaceEditText), so the system's own selection handles and menu
 * work across headings, lists and attachments. The saved block format and
 * Markdown import/export are unchanged (DocConverter converts on load/save).
 * This is the note editor (opened from MainActivity).
 */
class SurfaceEditorActivity : BaseActivity() {
    override val contentMaxDp = 720

    internal lateinit var note: Note
    private lateinit var surface: SingleSurfaceEditText
    private lateinit var editTitle: EditText
    private lateinit var metaChars: TextView
    private lateinit var metaDate: TextView
    private lateinit var recordingBar: TextView

    private val undoMgr = UndoManager()
    private var restoring = false
    private val handler = Handler(Looper.getMainLooper())
    private var snapshotRunnable: Runnable? = null
    private val audio by lazy { AudioController(this) }
    private var categories: List<Pair<Long, String>> = emptyList()
    private var playingPath: String? = null

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val name = withContext(Dispatchers.IO) { MediaFiles.import(this@SurfaceEditorActivity, uri) }
                if (name != null) attach(ImageAttachSpan(name, false, 0))
                else Toast.makeText(this@SurfaceEditorActivity, R.string.image_failed, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val drawResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val path = res.data?.getStringExtra("path")
        if (res.resultCode == RESULT_OK && path != null) attach(ImageAttachSpan(path, true, 0))
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startRecording() else Toast.makeText(this, R.string.mic_permission, Toast.LENGTH_LONG).show()
    }

    private val exportTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                syncNote()
                val ok = withContext(Dispatchers.IO) { Markdown.export(this@SurfaceEditorActivity, listOf(note), uri) }
                Toast.makeText(this@SurfaceEditorActivity, if (ok) R.string.export_done else R.string.cancel, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_editor_surface)

        surface = findViewById(R.id.surface)
        editTitle = findViewById(R.id.editTitle)
        editTitle.highlightColor = Accent.highlight(this)
        surface.highlightColor = Accent.highlight(this)
        metaChars = findViewById(R.id.metaChars)
        metaDate = findViewById(R.id.metaDate)
        recordingBar = findViewById(R.id.recordingBar)

        val id = intent.getLongExtra("note_id", 0L)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { Db.get(this@SurfaceEditorActivity).noteById(id) }
            note = loaded ?: Note()
            if (note.blocks.size > 1) {
                val lastIdx = note.blocks.size - 1
                note.blocks = note.blocks.filterIndexed { i, b ->
                    !(b is Block.Text && b.text.isBlank() && i != lastIdx)
                }.toMutableList()
            }
            if (note.blocks.isEmpty()) note.blocks.add(Block.Text(""))
            withContext(Dispatchers.IO) { categories = Db.get(this@SurfaceEditorActivity).categories() }

            if (note.type == Note.TYPE_TASK) {
                // the format bar stays: a task note can hold a picture, a
                // drawing or a clip like any other note
                findViewById<View>(R.id.btnMore).visibility = View.GONE
                findViewById<View>(R.id.btnDeleteTask).visibility = View.VISIBLE
                // his rule: in a task, completed items sink to the bottom
                surface.moveCheckedToBottom = true
            }
            applyTheme()
            restoring = true
            editTitle.textSize = FontScale.cardTitle(this@SurfaceEditorActivity) + 2f
            editTitle.typeface = FontScale.typeface(this@SurfaceEditorActivity) ?: Typeface.DEFAULT
            FontScale.applyWeight(editTitle)
            editTitle.setText(note.title)
            applyRender()
            restoring = false
            undoMgr.push(currentSnap())
            updateMeta()
            if (intent.getBooleanExtra("is_new", false)) surface.postDelayed({ focusBody(false) }, 200)
        }

        editTitle.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (restoring || !::note.isInitialized) return
                val t = s?.toString() ?: ""
                val nl = t.indexOf('\n')
                if (nl >= 0) {
                    restoring = true
                    s?.delete(nl, nl + 1)
                    restoring = false
                    note.title = editTitle.text.toString()
                    focusBody(true)
                    return
                }
                note.title = t
                scheduleSnapshot()
            }
        })
        editTitle.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) { focusBody(true); true } else false
        }
        editTitle.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_NEXT || actionId == EditorInfo.IME_ACTION_DONE) { focusBody(true); true } else false
        }

        surface.onContentChanged = { if (!restoring) scheduleSnapshot() }
        surface.onToggled = { snapshotNow(); scheduleSnapshot() }
        surface.onExitedEmptyItem = {
            // leaving an emptied item ends the list and leaves a plain line: the
            // caret stays there so he can keep writing lines (it used to jump
            // back to the title, which made the body feel single-line)
            surface.post { surface.requestFocus() }
        }
        surface.onImageTap = { sp -> showImageMenu(sp) }
        surface.onAudioTap = { sp -> togglePlay(sp) }
        surface.onPasteText = { committed -> handlePaste(committed) }
        surface.onPasteUri = { uri -> handlePasteImage(uri) }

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

    // ---------- surface <-> note ----------

    /** Re-bind render metrics (font, accent, theme) and reload the document. */
    private fun applyRender() {
        surface.bindRender(note.theme)
        surface.textSize = FontScale.body(this)
        surface.typeface = FontScale.typeface(this) ?: Typeface.DEFAULT
        surface.setBlocks(note.blocks)
        DocRender.clearBitmaps()
    }

    /** The surface's content as the saved block list. A trailing empty line
     *  is the document terminator: it is never saved as extra text. */
    internal fun syncNote() {
        if (!::note.isInitialized) return
        val bs = surface.toBlocks()
        val last = bs.lastOrNull()
        if (last is Block.Text) {
            var t = last.text
            while (t.endsWith("\n")) t = t.dropLast(1)
            if (t.length != last.text.length) {
                last.text = t
                last.spans = last.spans.mapNotNull { r ->
                    val z = minOf(r.end, t.length)
                    if (z > r.start) StyleRange(r.start, z, r.kind) else null
                }.toMutableList()
            }
        }
        if (bs.isEmpty()) bs.add(Block.Text(""))
        note.blocks = bs
    }

    private fun focusBody(atStart: Boolean) {
        surface.requestFocus()
        val len = surface.text?.length ?: 0
        surface.setSelection(if (atStart || len == 0) 0 else len - 1)
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(surface, InputMethodManager.SHOW_IMPLICIT)
    }

    // ---------- toolbar ----------

    /** Selection as a [start, end] range for line operations; a selection that
     *  ends right after a newline does not drag the next line in. */
    private fun selRange(): Pair<Int, Int> {
        val t = surface.text!!
        var a = minOf(surface.selectionStart, surface.selectionEnd).coerceIn(0, t.length)
        var z = maxOf(surface.selectionStart, surface.selectionEnd).coerceIn(0, t.length)
        if (!surface.hasFocus()) { a = 0; z = 0 }
        if (z > a && t[z - 1] == '\n') z -= 1
        return a to z
    }

    private fun showHeadingMenu(anchor: View) {
        if (!::note.isInitialized) return
        val t = surface.text ?: return
        val (a, z) = selRange()
        val ls = DocEditing.lineStart(t, a)
        val le = DocEditing.lineEnd(t, a)
        val cur = t.getSpans(ls, minOf(le + 1, t.length), HeadingSpan::class.java).firstOrNull()?.level ?: 0
        val items = listOf(
            PopupItem(getString(R.string.popup_normal), !DocEditing.lineIsStyled(t, ls, le)),
            PopupItem(getString(R.string.heading_1), cur == 1),
            PopupItem(getString(R.string.heading_2), cur == 2),
            PopupItem(getString(R.string.heading_3), cur == 3))
        smallPopup(anchor, items) { i ->
            snapshotNow()
            val (s2, e2) = selRange()
            surface.edit { d ->
                if (i == 0) DocEditing.clearParagraph(d, s2, e2)
                else {
                    clearList(d, s2, e2)
                    DocEditing.setHeading(d, s2, e2, if (cur == i) 0 else i)
                }
                null
            }
        }
    }

    private fun clearList(d: Editable, s: Int, e: Int) {
        DocEditing.removeSpans(d, ListSpan::class.java, DocEditing.lineStart(d, s), minOf(DocEditing.lineEnd(d, e) + 1, d.length))
    }

    private fun showListMenu(anchor: View) {
        if (!::note.isInitialized) return
        val t = surface.text ?: return
        val (a, _) = selRange()
        val ls = DocEditing.lineStart(t, a)
        val kind = DocEditing.listSpanAt(t, ls, DocEditing.lineEnd(t, a))?.kind
        smallPopup(anchor, listOf(
            PopupItem(getString(R.string.list_bullet), kind == Block.Checklist.KIND_BULLET),
            PopupItem(getString(R.string.list_number), kind == Block.Checklist.KIND_NUMBER),
            PopupItem(getString(R.string.list_check), kind == Block.Checklist.KIND_CHECK))) { i ->
            snapshotNow()
            val k = when (i) {
                0 -> Block.Checklist.KIND_BULLET
                1 -> Block.Checklist.KIND_NUMBER
                else -> Block.Checklist.KIND_CHECK
            }
            val (s2, e2) = selRange()
            surface.edit { d -> DocEditing.toolbarList(d, s2, e2, k); null }
        }
    }

    private fun showInlineMenu(anchor: View) {
        if (!::note.isInitialized) return
        val t = surface.text ?: return
        var (start, end) = selRange().let { minOf(surface.selectionStart, surface.selectionEnd).coerceIn(0, t.length) to
            maxOf(surface.selectionStart, surface.selectionEnd).coerceIn(0, t.length) }
        if (start == end) {
            val w = InlineStyles.wordAround(t.toString(), start)
            start = w.first; end = w.second
        }
        val s0 = start; val e0 = end
        val items = listOf(
            PopupItem(getString(R.string.style_bold), DocEditing.inlineCovered(t, s0, e0, InlineStyles.BOLD)),
            PopupItem(getString(R.string.style_italic), DocEditing.inlineCovered(t, s0, e0, InlineStyles.ITALIC)),
            PopupItem(getString(R.string.style_underline), DocEditing.inlineCovered(t, s0, e0, InlineStyles.UNDERLINE)),
            PopupItem(getString(R.string.style_strike), DocEditing.inlineCovered(t, s0, e0, InlineStyles.STRIKE)))
        smallPopup(anchor, items) { i ->
            if (e0 <= s0) {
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
            surface.edit { d -> DocEditing.toggleInline(d, s0, e0, kind); null }
        }
    }

    private fun toggleQuote() {
        if (!::note.isInitialized) return
        snapshotNow()
        val (s2, e2) = selRange()
        surface.edit { d ->
            clearList(d, s2, e2)
            DocEditing.toggleQuote(d, s2, e2)
            null
        }
    }

    // ---------- attachments ----------

    internal fun attach(span: Any) {
        if (!::note.isInitialized) return
        snapshotNow()
        val t = surface.text ?: return
        // the toolbar button took the focus, but the caret is still where he
        // was typing: insert there, not at the end of the note
        val pos = surface.selectionEnd.coerceIn(0, t.length)
        surface.edit { d -> DocEditing.insertAttachment(d, pos, span) }
        updateMeta()
        scheduleSnapshot()
        // the new row can be below the fold: bring it into view
        surface.post { bringLineIntoView(pos) }
    }

    /** Scroll the page so the line holding [offset] is visible. */
    private fun bringLineIntoView(offset: Int) {
        val layout = surface.layout ?: return
        if (surface.text == null) return
        val line = layout.getLineForOffset(offset.coerceIn(0, surface.text!!.length))
        val top = layout.getLineTop(line)
        val bottom = layout.getLineBottom(line)
        surface.requestRectangleOnScreen(android.graphics.Rect(0, top, surface.width, bottom), true)
    }

    private fun showImageMenu(sp: ImageAttachSpan) {
        val names = listOf(getString(R.string.size_large), getString(R.string.size_medium), getString(R.string.size_small))
        val items = listOf(PopupItem(getString(R.string.open_image))) +
            names.mapIndexed { i, name -> PopupItem(name, sp.size == i) } +
            PopupItem(getString(R.string.delete), red = true)
        smallPopup(surface, items, centered = true) { i ->
            val t = surface.text ?: return@smallPopup
            val s = t.getSpanStart(sp)
            if (s < 0) return@smallPopup
            when {
                i == 0 -> openImage(sp.path)
                i in 1..3 -> {
                    snapshotNow()
                    surface.edit { d ->
                        d.removeSpan(sp)
                        d.setSpan(ImageAttachSpan(sp.path, sp.drawing, i - 1), s, s + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        null
                    }
                    scheduleSnapshot()
                }
                else -> {
                    snapshotNow()
                    surface.edit { d ->
                        d.delete(s, minOf(s + 2, d.length)) // placeholder + its newline
                        s.coerceAtMost(maxOf(0, d.length - 1))
                    }
                    updateMeta()
                    scheduleSnapshot()
                }
            }
        }
    }

    private fun openImage(path: String) {
        try {
            val uri: Uri = FileProvider.getUriForFile(this, "com.temzit.notes.fileprovider", MediaFiles.file(this, path))
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "image/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {}
    }

    private fun togglePlay(sp: AudioAttachSpan) {
        if (audio.isPlaying) {
            val same = playingPath == sp.path
            audio.stopPlayer(); markPlaying(null)
            if (same) return
        }
        if (audio.play(sp.path) { markPlaying(null) }) markPlaying(sp.path)
    }

    private val tickHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (playingPath == null) return
            playingPath?.let { surface.redrawAttachments(it) } // seconds + waveform progress
            tickHandler.postDelayed(this, 200)
        }
    }

    /** Playing clip changed: tell the renderer and drive the seconds counter. */
    private fun markPlaying(path: String?) {
        val old = playingPath
        playingPath = path
        DocRender.playingPath = path
        DocRender.playbackPositionMs = {
            try { audio.player?.currentPosition?.toLong() ?: 0L } catch (_: Exception) { 0L }
        }
        tickHandler.removeCallbacks(tick)
        if (path != null) tickHandler.post(tick)
        old?.let { surface.redrawAttachments(it) }
        path?.let { surface.redrawAttachments(it) }
    }

    // ---------- paste ----------

    private fun handlePasteImage(uri: Uri): Boolean {
        val type = try { contentResolver.getType(uri) } catch (_: Exception) { null } ?: return false
        if (!type.startsWith("image/")) return false
        val name = MediaFiles.import(this, uri) ?: return false
        attach(ImageAttachSpan(name, false, 0))
        return true
    }

    /** [committed]: text the IME is about to insert (keyboard paste) or null
     *  for the context-menu path. Same rules as the block editor: the IME path
     *  never reads the clipboard; only multi-line markdown counts. */
    private fun handlePaste(committed: String?): Boolean {
        val text: String
        if (committed != null) {
            if (!committed.contains('\n')) return false
            text = committed
        } else {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clip = cm.primaryClip
            val item = if (clip != null && clip.itemCount > 0) clip.getItemAt(0) else null
            item?.uri?.let { if (handlePasteImage(it)) return true }
            text = try { item?.coerceToText(this)?.toString() } catch (_: Exception) { null } ?: return false
        }
        if (!Markdown.looksLikeMarkdown(text)) return false
        val blocks = Markdown.parseForPaste(text)
        if (blocks.isEmpty()) return false
        snapshotNow()
        val a = surface.selectionStart; val z = surface.selectionEnd
        surface.edit { d -> DocEditing.insertBlocksAt(d, a, z, blocks) }
        updateMeta()
        scheduleSnapshot()
        return true
    }

    // ---------- audio recording ----------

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
        attach(AudioAttachSpan(res.first, res.second))
    }

    // ---------- undo / redo ----------

    private fun currentSnap(): Pair<String, String> { syncNote(); return note.title to note.blocksJson() }

    internal fun snapshotNow() {
        if (restoring || !::note.isInitialized) return
        undoMgr.push(currentSnap())
    }

    private fun scheduleSnapshot() {
        if (restoring) return
        snapshotRunnable?.let { handler.removeCallbacks(it) }
        val r = Runnable { snapshotNow(); updateMeta() }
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
        val sel = surface.selectionStart
        note.title = s.first
        note.blocks = Note.parseBlocks(s.second)
        editTitle.setText(note.title)
        surface.setBlocks(note.blocks)
        surface.setSelection(sel.coerceIn(0, surface.text?.length ?: 0))
        restoring = false
        updateMeta()
    }

    // ---------- meta & save ----------

    internal fun updateMeta() {
        if (!::note.isInitialized) return
        syncNote()
        metaChars.text = "${note.charCount()} ${getString(R.string.chars_unit)}"
        metaDate.text = Fmt.editor(this, note.created)
    }

    private fun saveSync() {
        if (!::note.isInitialized) return
        syncNote()
        NoteSaver.save(this, note)
    }

    private fun saveAndFinish() {
        saveSync()
        finish()
    }

    override fun onPause() {
        super.onPause()
        if (audio.isRecording) stopRecording()
        audio.stopPlayer()
        markPlaying(null)
        saveSync()
    }

    override fun onDestroy() {
        super.onDestroy()
        audio.stopPlayer()
        markPlaying(null)
        audio.releaseRecorder()
    }

    // ---------- theme, popups, overflow, copy (shared with the block editor) ----------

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
                if (i == Themes.DEFAULT) setStroke(dp(1f), ContextCompat.getColor(this@SurfaceEditorActivity, R.color.divider))
            }
            val d = android.graphics.drawable.LayerDrawable(arrayOf(outline, fill))
            d.setLayerInset(1, dp(4f), dp(4f), dp(4f), dp(4f))
            sw.background = d
            sw.setOnClickListener {
                note.theme = i
                applyTheme()
                // block text colors follow the theme
                applyRender()
                buildThemeStrip()
                saveSync()
            }
            row.addView(sw)
        }
    }

    private fun opt(base: String, active: Boolean) = if (active) "\u2713 $base" else base

    /** One row of a small popup. [icon] is a drawable res; the icon sits on the
     *  start side of the row (the right side in Arabic). */
    internal data class PopupItem(
        val label: String,
        val active: Boolean = false,
        val red: Boolean = false,
        val icon: Int = 0
    )

    /** Build the popup's rows: an icon (when given) then the label, so in a
     *  right-to-left screen the icons line up along the right edge. */
    internal fun buildPopupContent(items: List<PopupItem>, onPick: (Int) -> Unit): LinearLayout {
        val d = resources.displayMetrics.density
        // the rows must follow the app's direction: a popup view is detached
        // from the activity's hierarchy, so it would otherwise resolve LTR and
        // put the icons on the left in Arabic
        val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
        }
        items.forEachIndexed { i, item ->
            val color = ContextCompat.getColor(this,
                if (item.red) R.color.red_record else R.color.text_main)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((14 * d).toInt(), (9 * d).toInt(), (14 * d).toInt(), (9 * d).toInt())
                setOnClickListener { onPick(i) }
            }
            if (item.icon != 0) {
                val iv = ImageView(this).apply {
                    setImageResource(item.icon)
                    setColorFilter(color)
                }
                val lp = LinearLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt())
                lp.marginEnd = (12 * d).toInt()
                row.addView(iv, lp)
            }
            val tv = TextView(this).apply {
                text = opt(item.label, item.active)
                textSize = 15f
                setTextColor(color)
            }
            row.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            col.addView(row)
        }
        return col
    }

    /** Small shared popup: white surface, slightly rounded corners, narrow.
     *  Non-focusable so the editor keeps focus and the keyboard stays open.
     *  [centered]: image menu shows in the middle of the screen; the format-bar
     *  menus open UPWARD above their anchor so the keyboard never covers them.
     *  Shown via anchor.post so the opening touch cannot dismiss it (v35). */
    private fun smallPopup(anchor: View, items: List<PopupItem>, centered: Boolean = false, dropDown: Boolean = false, onPick: (Int) -> Unit) {
        val d = resources.displayMetrics.density
        lateinit var pw: android.widget.PopupWindow
        val col = buildPopupContent(items) { i ->
            pw.dismiss()
            onPick(i)
        }
        pw = android.widget.PopupWindow(
            col, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, true)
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


    /** The note menu's rows: an icon each, and no jargon in the labels. */
    internal fun overflowItems(): List<PopupItem> = listOf(
        PopupItem(getString(if (note.pinned) R.string.unpin else R.string.pin_to_top),
            icon = R.drawable.ic_pin),
        PopupItem(getString(R.string.move_to_category), icon = R.drawable.ic_move),
        PopupItem(getString(R.string.copy_note), icon = R.drawable.ic_copy),
        PopupItem(getString(R.string.export_note), icon = R.drawable.ic_share),
        PopupItem(getString(R.string.delete), red = true, icon = R.drawable.ic_delete))

    private fun showOverflow(anchor: View) {
        if (!::note.isInitialized) return
        // same white/dark rounded popup as the format-bar menus, dropping DOWN
        // from the top-corner button
        smallPopup(anchor, overflowItems(), dropDown = true) { i ->
            when (i) {
                0 -> togglePin()
                1 -> showCategoryPicker()
                2 -> copyNote()
                3 -> { saveSync(); exportTree.launch(null) }
                4 -> confirmDelete()
            }
        }
    }

    /** His request: an option to pin a note at the top of the list. */
    internal fun togglePin() {
        if (!::note.isInitialized) return
        note.pinned = NotePins.targetState(listOf(note))
        note.updated = System.currentTimeMillis()
        saveSync()
        Toast.makeText(this,
            if (note.pinned) R.string.pin_done else R.string.unpin_done,
            Toast.LENGTH_SHORT).show()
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
                    val db = Db.get(this@SurfaceEditorActivity)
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

    internal fun notePlainText(): String {
        syncNote()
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

    }
