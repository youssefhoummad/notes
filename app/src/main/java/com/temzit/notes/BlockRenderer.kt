package com.temzit.notes

import android.graphics.Paint
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Builds the block views of the editor (text paragraphs, checklists, images,
 * audio clips) and keeps their text/span styling in sync with the model.
 * Moved verbatim out of EditorActivity: every interaction with editing state
 * (focus, restore flag, snapshots) goes back through the activity [act].
 */
class BlockRenderer(private val act: EditorActivity) {

    /** One uniform vertical gap after EVERY block (paragraph, heading, list,
     *  quote, image, audio). */
    private fun uniformGap(v: View) {
        val lp = (v.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.bottomMargin = (BLOCK_GAP_DP * act.resources.displayMetrics.density).toInt()
        v.layoutParams = lp
    }

    fun makeBlockView(index: Int, b: Block): View {
        val inf = LayoutInflater.from(act)
        val view = when (b) {
            is Block.Text -> {
                val e = inf.inflate(R.layout.block_text, act.blocksContainer, false) as EditText
                // headings breathe above: extra space between a heading and the block before it
                if (b.heading > 0 && index > 0) {
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    lp.topMargin = (20 * act.resources.displayMetrics.density).toInt()
                    e.layoutParams = lp
                }
                // quote: accent stripe on the start side + indent
                if (b.quote) {
                    val d = act.resources.displayMetrics.density
                    // quote stripe follows the chosen accent
                    val qd = (androidx.core.content.ContextCompat.getDrawable(act, R.drawable.quote_bg)
                        as android.graphics.drawable.LayerDrawable)
                    qd.mutate()
                    qd.getDrawable(0).setTint(Accent.current(act))
                    e.background = qd
                    e.setPaddingRelative((14 * d).toInt() + 3, e.paddingTop, e.paddingEnd, e.paddingBottom)
                    // stripe + indent follow the text direction, not the phone locale
                    e.layoutDirection = dirOf(b.text)
                }
                e.hint = if (index == act.note.blocks.size - 1) act.getString(R.string.hint_body) else null
                (e as? PasteEditText)?.let { pet ->
                    pet.onPasteText = { committed -> act.handlePaste(e, b, committed) }
                    pet.onPasteUri = { uri -> act.handlePasteImage(uri) }
                    pet.cross = act.cross
                    // soft keyboards delete via deleteSurroundingText (no key event)
                    pet.onBackspaceAtStart = { act.backspaceAtTextStart(act.note.blocks.indexOf(b), b) }
                }
                e.setText(buildStyled(b))
                // themed notes take the theme's text colors (default = app colors)
                e.setTextColor(ThemeColors.textPrimary(act, act.note.theme))
                e.setHintTextColor(ThemeColors.textFaint(act, act.note.theme))
                // linkified URLs: accent-colored, lifted when the accent would
                // vanish on this background (charcoal in dark mode)
                e.setLinkTextColor(Accent.forLinks(act, ThemeColors.bgColor(act, act.note.theme,
                    androidx.core.content.ContextCompat.getColor(act, R.color.editor_bg))))
                // text-selection highlight follows the accent too
                e.highlightColor = Accent.highlight(act)
                e.movementMethod = android.text.method.LinkMovementMethod.getInstance()
                LinkSpans.apply(e.text)
                applyTextStyle(e, b)
                e.setOnKeyListener { _, keyCode, event ->
                    if (keyCode == KeyEvent.KEYCODE_DEL && event.action == KeyEvent.ACTION_DOWN
                        && e.selectionStart == 0 && e.selectionEnd == 0) {
                        // resolve the index at event time: reused views may have moved
                        act.backspaceAtTextStart(act.note.blocks.indexOf(b), b)
                    } else false
                }
                e.setOnFocusChangeListener { _, has -> if (has) { act.focusedText = e to b; act.focusedList = null } }
                e.addTextChangedListener(object : TextWatcher {
                    // position of a just-inserted newline, or -1 (many IMEs deliver
                    // Enter only as a text insertion, with no key event at all)
                    private var nlPos = -1
                    // position of a just-typed space (for "1. " / "- " list shortcuts)
                    private var spPos = -1
                    override fun beforeTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {}
                    override fun onTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {
                        nlPos = if (c == 1 && s != null && a < s.length && s[a] == '\n') a else -1
                        spPos = if (x == 0 && c == 1 && s != null && a < s.length && s[a] == ' ') a else -1
                    }
                    override fun afterTextChanged(s: Editable?) {
                        if (act.restoring) return
                        val p = nlPos
                        nlPos = -1
                        val sp = spPos
                        spPos = -1
                        if (sp >= 0 && s != null) {
                            val kind = ListEditing.listPrefixKind(s, sp)
                            if (kind != null) {
                                // drop the typed "1. " / "- " (the delete re-enters this watcher
                                // and syncs the model), then turn that line into a list
                                val ls = ListEditing.lineStart(s, sp)
                                s.delete(ls, sp + 1)
                                act.convertLineToList(b, ls, kind)
                                return
                            }
                        }
                        b.text = s?.toString() ?: ""
                        if (s != null) syncSpansFromEditable(b, s)
                        if (s != null) LinkSpans.apply(s)
                        // uniform Enter rule (BlockOps): Enter on an empty styled
                        // line exits the style; anything else is a plain newline
                        if (p >= 0) act.handleEnterOnText(b, p)
                        act.updateMeta()
                        act.scheduleSnapshot()
                    }
                })
                e
            }
            is Block.Image -> {
                val v = inf.inflate(R.layout.block_image, act.blocksContainer, false)
                val iv = v.findViewById<ImageView>(R.id.blockImage)
                v.post {
                    val cw = act.blocksContainer.width.takeIf { it > 0 } ?: act.resources.displayMetrics.widthPixels
                    val lp = v.layoutParams as LinearLayout.LayoutParams
                    lp.width = when (b.size) {
                        1 -> (cw * 0.65f).toInt()
                        2 -> (cw * 0.40f).toInt()
                        else -> ViewGroup.LayoutParams.MATCH_PARENT
                    }
                    lp.gravity = Gravity.CENTER_HORIZONTAL
                    v.layoutParams = lp
                }
                val w = act.resources.displayMetrics.widthPixels
                act.lifecycleScope.launch {
                    val bmp = withContext(Dispatchers.IO) { MediaFiles.thumb(act, b.path, w) }
                    if (bmp != null) iv.setImageBitmap(bmp)
                }
                // tap opens a small menu (resize + delete); long-press opens the image
                iv.setOnClickListener { act.showImageMenu(v, b) }
                iv.setOnLongClickListener { act.openImage(b.path); true }
                v
            }
            is Block.Audio -> {
                val v = inf.inflate(R.layout.block_audio, act.blocksContainer, false)
                val label = v.findViewById<TextView>(R.id.audioLabel)
                val play = v.findViewById<ImageButton>(R.id.audioPlay)
                label.text = "${act.getString(R.string.audio_clip)} · ${Fmt.duration(b.durationMs)}"
                play.setOnClickListener { act.togglePlay(b, play) }
                v.findViewById<ImageButton>(R.id.audioDelete).setOnClickListener {
                    act.snapshotNow()
                    act.stopPlayer()
                    val ai = act.note.blocks.indexOf(b)
                    if (ai >= 0) act.removeBlock(ai)
                }
                v
            }
            is Block.Checklist -> {
                val v = inf.inflate(R.layout.block_checklist, act.blocksContainer, false)
                val box = v.findViewById<LinearLayout>(R.id.checkItems)
                fun rebuildRows() {
                    box.removeAllViews()
                    b.items.forEachIndexed { ii, item -> box.addView(makeCheckRow(b, ii, item, box)) }
                }
                rebuildRows()
                v.findViewById<TextView>(R.id.checkAdd).visibility =
                    if (act.note.type == Note.TYPE_TASK) View.VISIBLE else View.GONE
                v.findViewById<TextView>(R.id.checkAdd).setOnClickListener {
                    val blockIndex = act.note.blocks.indexOf(b)
                    b.items.add(CheckItem("", false))
                    act.pendingFocusBlock = blockIndex
                    act.pendingFocusItem = b.items.size - 1
                    act.rebuildBlocks()
                    act.scheduleSnapshot()
                }
                v
            }
        }
        uniformGap(view)
        return view
    }

    private companion object {
        const val BLOCK_GAP_DP = 14
    }

    private fun makeCheckRow(b: Block.Checklist, ii: Int, item: CheckItem, box: LinearLayout): View {
        val row = LayoutInflater.from(act).inflate(R.layout.item_checklist_edit, box, false)
        val cb = row.findViewById<CheckBox>(R.id.editCheck)
        val marker = row.findViewById<TextView>(R.id.editMarker)
        val et = row.findViewById<EditText>(R.id.editText)
        // wrap long items onto further lines instead of scrolling sideways; the
        // soft-keyboard key stays "done" (Enter still adds the next item)
        et.isSingleLine = false
        et.setRawInputType(android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        et.setHorizontallyScrolling(false)
        et.maxLines = Int.MAX_VALUE
        et.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        // check mark and selection highlight follow the chosen accent
        cb.buttonTintList = Accent.checkboxTint(act)
        et.highlightColor = Accent.highlight(act)
        et.setHintTextColor(ThemeColors.textFaint(act, act.note.theme))
        marker.setTextColor(ThemeColors.textPrimary(act, act.note.theme))
        val del = row.findViewById<ImageButton>(R.id.editDelete)
        del.visibility = if (act.note.type == Note.TYPE_TASK) View.VISIBLE else View.GONE

        if (b.kind == Block.Checklist.KIND_CHECK) {
            cb.visibility = View.VISIBLE
            marker.visibility = View.GONE
        } else {
            cb.visibility = View.GONE
            marker.visibility = View.VISIBLE
            marker.text = if (b.kind == Block.Checklist.KIND_NUMBER) "${ii + 1}." else "•"
            marker.textSize = FontScale.body(act)
        }

        // keep the caller's flag: mid-rebuild (e.g. inside undo restore) the
        // outer restoring=true must survive this block's own setText
        val prevRestoring = act.restoring
        act.restoring = true
        et.textSize = FontScale.body(act)
        et.typeface = FontScale.typeface(act) ?: Typeface.DEFAULT
        et.setText(item.text)
        act.restoring = prevRestoring
        et.setOnFocusChangeListener { _, has -> if (has) { act.focusedList = Triple(et, b, ii); act.focusedText = null } }
        cb.setOnCheckedChangeListener(null)
        cb.isChecked = item.done
        styleCheckText(et, b.kind == Block.Checklist.KIND_CHECK && item.done)

        cb.setOnCheckedChangeListener { _, checked ->
            item.done = checked
            styleCheckText(et, checked)
            act.scheduleSnapshot()
        }
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (act.restoring) return
                item.text = s?.toString() ?: ""
                act.updateMeta()
                act.scheduleSnapshot()
            }
        })
        // item index resolved at event time (identity, not equals: two empty
        // items are equal data classes)
        fun idx() = b.items.indexOfFirst { it === item }
        et.setOnEditorActionListener { _, _, event ->
            // soft-keyboard Enter arrives as an editor action with no key event;
            // real key events are handled by the key listener below
            if (event == null && idx() >= 0) {
                act.enterOnCheckItem(b, idx(), et.selectionStart)
                return@setOnEditorActionListener true
            }
            false
        }
        et.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_ENTER -> {
                    if (idx() >= 0) act.enterOnCheckItem(b, idx(), et.selectionStart)
                    true
                }
                KeyEvent.KEYCODE_DEL -> {
                    if (et.selectionStart == 0 && et.selectionEnd == 0 && idx() >= 0) {
                        act.backspaceOnCheckItem(b, idx())
                        true
                    } else false
                }
                else -> false
            }
        }
        (et as? PasteEditText)?.cross = act.cross
        (et as? PasteEditText)?.onBackspaceAtStart = {
            if (idx() >= 0) { act.backspaceOnCheckItem(b, idx()); true } else false
        }
        // list rows follow the TEXT direction (RTL when empty), not the phone locale
        row.layoutDirection = dirOf(item.text)
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, x: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val want = dirOf(s?.toString() ?: "")
                if (row.layoutDirection != want) row.layoutDirection = want
            }
        })
        del.setOnClickListener {
            val at = idx()
            if (at < 0) return@setOnClickListener
            b.items.removeAt(at)
            if (b.items.isNotEmpty()) {
                // cursor goes to the end of the previous item (or the start of
                // the new first item when the first one was removed)
                val target = if (at > 0) at - 1 else 0
                act.pendingFocusBlock = act.note.blocks.indexOf(b)
                act.pendingFocusItem = target
                act.pendingSel = if (at > 0) b.items[target].text.length else 0
            }
            act.rebuildBlocks()
            act.updateMeta()
            act.scheduleSnapshot()
        }
        return row
    }

    /** First strong character decides; no strong character (empty line) = RTL,
     *  the UI language's own direction. */
    private fun dirOf(s: String): Int {
        for (c in s) {
            when (Character.getDirectionality(c)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return View.LAYOUT_DIRECTION_LTR
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return View.LAYOUT_DIRECTION_RTL
                else -> {}
            }
        }
        return if (Lang.isRtl(act)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    private fun styleCheckText(et: EditText, done: Boolean) {
        if (done) {
            et.paintFlags = et.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            et.setTextColor(ThemeColors.textFaint(act, act.note.theme))
        } else {
            et.paintFlags = et.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            et.setTextColor(ThemeColors.textPrimary(act, act.note.theme))
        }
    }

    internal fun buildStyled(b: Block.Text): CharSequence {
        val ss = SpannableString(b.text)
        val len = b.text.length
        for (r in b.spans) {
            val a = r.start.coerceIn(0, len)
            val z = r.end.coerceIn(0, len)
            if (z <= a) continue
            when (r.kind) {
                InlineStyles.BOLD -> ss.setSpan(StyleSpan(Typeface.BOLD), a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineStyles.ITALIC -> ss.setSpan(StyleSpan(Typeface.ITALIC), a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineStyles.STRIKE -> ss.setSpan(StrikethroughSpan(), a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                InlineStyles.UNDERLINE -> ss.setSpan(UnderlineSpan(), a, z, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return ss
    }

    private fun syncSpansFromEditable(b: Block.Text, s: Editable) {
        val out = mutableListOf<StyleRange>()
        s.getSpans(0, s.length, StyleSpan::class.java).forEach { sp ->
            val rs = s.getSpanStart(sp)
            val re = s.getSpanEnd(sp)
            if (re <= rs) return@forEach
            if (sp.style == Typeface.BOLD || sp.style == Typeface.BOLD_ITALIC) out.add(StyleRange(rs, re, InlineStyles.BOLD))
            if (sp.style == Typeface.ITALIC || sp.style == Typeface.BOLD_ITALIC) out.add(StyleRange(rs, re, InlineStyles.ITALIC))
        }
        s.getSpans(0, s.length, StrikethroughSpan::class.java).forEach { sp ->
            val rs = s.getSpanStart(sp)
            val re = s.getSpanEnd(sp)
            if (re > rs) out.add(StyleRange(rs, re, InlineStyles.STRIKE))
        }
        s.getSpans(0, s.length, UnderlineSpan::class.java).forEach { sp ->
            val rs = s.getSpanStart(sp)
            val re = s.getSpanEnd(sp)
            if (re > rs) out.add(StyleRange(rs, re, InlineStyles.UNDERLINE))
        }
        InlineStyles.normalize(out, s.length)
        b.spans = out
    }

    private fun applyTextStyle(e: EditText, b: Block.Text) {
        var flags = e.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        if (b.strike) flags = flags or Paint.STRIKE_THRU_TEXT_FLAG
        e.paintFlags = flags
        e.textSize = if (b.heading > 0) FontScale.body(act) + FontScale.headingDelta(b.heading) else FontScale.body(act)
        val style = when {
            (b.heading > 0 || b.bold) && b.italic -> Typeface.BOLD_ITALIC
            b.heading > 0 || b.bold -> Typeface.BOLD
            b.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        e.setTypeface(FontScale.typeface(act) ?: Typeface.DEFAULT, style)
    }
}
