package com.temzit.notes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.Editable
import android.text.style.BackgroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.appcompat.view.ActionMode
import androidx.core.widget.NestedScrollView

/**
 * A selection that spans several blocks. Android's own selection (and its
 * handles) lives inside ONE EditText, so Select All and handle-dragging stopped
 * at the block edge. This keeps a start and an end position over ALL the text
 * fields of the note (paragraphs and list items, in order), paints them with a
 * highlight span, and gives two draggable handles that can move into any field.
 * Every long-press / double-tap selection is adopted into this (see PasteEditText).
 */
class CrossSelection(private val act: EditorActivity) {

    private class Hl(color: Int) : BackgroundColorSpan(color)

    var active = false
        private set
    private var loEt: EditText? = null
    private var hiEt: EditText? = null
    private var loOff = 0
    private var hiOff = 0
    private var mode: ActionMode? = null
    private var startHandle: Handle? = null
    private var endHandle: Handle? = null
    private var scrollListener: android.view.ViewTreeObserver.OnScrollChangedListener? = null
    private var syncing = false

    /** Every text field of the note, in reading order. */
    fun fields(): List<EditText> {
        val out = ArrayList<EditText>()
        val box = act.blocksContainer
        for (i in 0 until box.childCount) {
            val v = box.getChildAt(i)
            if (v is EditText) { out.add(v); continue }
            val items = v.findViewById<ViewGroup>(R.id.checkItems) ?: continue
            for (j in 0 until items.childCount) {
                items.getChildAt(j).findViewById<EditText>(R.id.editText)?.let { out.add(it) }
            }
        }
        return out
    }

    // ---- logic (no geometry) -------------------------------------------------

    /** Selects the whole note. */
    fun selectAll() {
        val f = fields()
        if (f.isEmpty()) return
        begin(f.first(), 0, f.last(), f.last().text.length)
    }

    /** Starts from the current selection of [et] so its handles can then leave the block. */
    fun extendFrom(et: EditText, from: Int = minOf(et.selectionStart, et.selectionEnd), to: Int = maxOf(et.selectionStart, et.selectionEnd)) {
        val len = et.text.length
        val s = from.coerceIn(0, len)
        val e = to.coerceIn(0, len)
        begin(et, s, et, e)
    }

    /** True when the selection is exactly [s, e) of [et] (already adopted). */
    fun coversOnly(et: EditText, s: Int, e: Int) = loEt === et && hiEt === et && loOff == s && hiOff == e

    /** Moves one end to [off] of field number [fieldIndex]; the other end stays. */
    fun moveEnd(start: Boolean, fieldIndex: Int, off: Int) {
        if (!active) return
        val f = fields()
        if (fieldIndex !in f.indices) return
        val et = f[fieldIndex]
        val o = off.coerceIn(0, et.text.length)
        var li = f.indexOf(loEt); var hi = f.indexOf(hiEt)
        if (li < 0 || hi < 0) { end(); return }
        if (start) { loEt = et; loOff = o; li = fieldIndex } else { hiEt = et; hiOff = o; hi = fieldIndex }
        // the ends never cross: the moved end stops at the other one
        if (li > hi || (li == hi && loOff > hiOff)) {
            if (start) { hiEt = loEt; hiOff = loOff } else { loEt = hiEt; loOff = hiOff }
        }
        syncNative()
        paint()
        placeHandles()
    }

    fun selectedText(): String {
        if (!active) return ""
        val f = fields()
        val li = f.indexOf(loEt); val hi = f.indexOf(hiEt)
        if (li < 0 || hi < 0) return ""
        val sb = StringBuilder()
        for (i in li..hi) {
            val t = f[i].text
            val s = if (i == li) loOff.coerceIn(0, t.length) else 0
            val e = if (i == hi) hiOff.coerceIn(0, t.length) else t.length
            if (i > li) sb.append('\n')
            sb.append(t.subSequence(s, maxOf(s, e)))
        }
        return sb.toString()
    }

    fun copy() {
        val t = selectedText()
        if (t.isEmpty()) return
        (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(null, t))
    }

    fun share() {
        val t = selectedText()
        if (t.isEmpty()) return
        val send = android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, t)
        try { act.startActivity(android.content.Intent.createChooser(send, null)) } catch (_: Exception) {}
    }

    fun cut() {
        if (!active) return
        copy()
        val keep = loEt!!; val at = loOff
        deleteRange()
        end()
        keep.requestFocus()
        keep.setSelection(at.coerceIn(0, keep.text.length))
        act.scheduleSnapshot()
    }

    private fun deleteRange() {
        val f = fields()
        val li = f.indexOf(loEt); val hi = f.indexOf(hiEt)
        if (li < 0 || hi < 0) return
        act.snapshotNow()
        for (i in hi downTo li) {
            val ed = f[i].text
            val s = if (i == li) loOff.coerceIn(0, ed.length) else 0
            val e = if (i == hi) hiOff.coerceIn(0, ed.length) else ed.length
            if (e > s) ed.delete(s, e)
        }
    }

    /** Replaces the selection with the clipboard (through the field's own paste path). */
    fun paste() {
        if (!active) return
        val keep = loEt ?: return
        val at = loOff.coerceIn(0, keep.text.length)
        if (loEt === hiEt) {
            val e = hiOff.coerceIn(0, keep.text.length)
            end()
            keep.requestFocus()
            keep.setSelection(at, e)
        } else {
            deleteRange()
            end()
            keep.requestFocus()
            keep.setSelection(at.coerceIn(0, keep.text.length))
        }
        keep.onTextContextMenuItem(android.R.id.paste)
    }

    /** The user moved the caret / selection of the mirrored field: the note-wide selection is over. */
    fun onFieldSelection(et: EditText) {
        if (!active || syncing || et !== loEt || loEt !== hiEt) return
        if (et.selectionStart == loOff && et.selectionEnd == hiOff) return
        et.post { if (active && (et.selectionStart != loOff || et.selectionEnd != hiOff)) end() }
    }

    /** One field: mirror the range as that field's own selection (so the bold /
     *  italic toolbar keeps working on it). Several fields: no focused field, no keyboard. */
    private fun syncNative() {
        syncing = true
        try {
            val f = fields()
            val single = loEt === hiEt && loEt != null
            f.forEach { et ->
                if (single && et === loEt) {
                    val len = et.text.length
                    val s = loOff.coerceIn(0, len); val e = hiOff.coerceIn(0, len)
                    if (et.selectionStart != s || et.selectionEnd != e) android.text.Selection.setSelection(et.text, s, e)
                } else if (et.hasSelection()) android.text.Selection.setSelection(et.text, et.selectionEnd)
            }
            if (!single) {
                act.currentFocus?.let {
                    it.clearFocus()
                    (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(it.windowToken, 0)
                }
            }
        } finally { syncing = false }
    }

    private fun begin(a: EditText, ao: Int, b: EditText, bo: Int) {
        end()
        loEt = a; loOff = ao; hiEt = b; hiOff = bo
        active = true
        syncNative()
        paint()
        showHandles()
        mode = act.startSupportActionMode(object : ActionMode.Callback {
            override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean {
                val flags = MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT
                menu.add(0, 1, 0, android.R.string.copy).setShowAsAction(flags)
                menu.add(0, 2, 1, android.R.string.cut).setShowAsAction(flags)
                menu.add(0, 4, 2, android.R.string.paste).setShowAsAction(flags)
                menu.add(0, 3, 3, android.R.string.selectAll).setShowAsAction(flags)
                menu.add(0, 5, 4, R.string.share_selection).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                return true
            }
            override fun onPrepareActionMode(m: ActionMode, menu: Menu) = false
            override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
                when (item.itemId) {
                    1 -> { copy(); end() }
                    2 -> cut()
                    3 -> selectAll()
                    4 -> paste()
                    5 -> { share(); end() }
                }
                return true
            }
            override fun onDestroyActionMode(m: ActionMode) {
                mode = null
                end()
            }
        })
    }

    /** Clears the highlight and the handles. Safe to call at any time. */
    fun end() {
        if (!active && mode == null && startHandle == null) return
        active = false
        fields().forEach { clearSpans(it.text) }
        hideHandles()
        val m = mode
        mode = null
        m?.finish()
        loEt = null; hiEt = null
    }

    private fun clearSpans(ed: Editable) {
        ed.getSpans(0, ed.length, Hl::class.java).forEach { ed.removeSpan(it) }
    }

    private fun paint() {
        val f = fields()
        val li = f.indexOf(loEt); val hi = f.indexOf(hiEt)
        val color = Accent.highlight(act)
        f.forEachIndexed { i, et ->
            val ed = et.text
            clearSpans(ed)
            if (li < 0 || i < li || i > hi) return@forEachIndexed
            val s = if (i == li) loOff.coerceIn(0, ed.length) else 0
            val e = if (i == hi) hiOff.coerceIn(0, ed.length) else ed.length
            if (e > s) ed.setSpan(Hl(color), s, e, Editable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    // ---- geometry: handles ----------------------------------------------------

    private fun decor(): FrameLayout = act.window.decorView as FrameLayout
    private fun dp(v: Float) = (v * act.resources.displayMetrics.density).toInt()

    private inner class Handle(val isStart: Boolean) : View(act) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Accent.current(act) }
        override fun onDraw(c: Canvas) {
            val r = width / 2f
            val d = resources.displayMetrics.density
            c.drawRect(r - 1.5f * d, 0f, r + 1.5f * d, r, paint)
            c.drawCircle(r, width * 0.75f, r * 0.75f, paint)
        }
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); return true }
                MotionEvent.ACTION_MOVE -> {
                    dragTo(isStart, ev.rawX, ev.rawY - width * 0.9f)
                    autoScroll(ev.rawY)
                    return true
                }
            }
            return true
        }
    }

    private fun showHandles() {
        val size = dp(28f)
        startHandle = Handle(true).also { decor().addView(it, FrameLayout.LayoutParams(size, size)) }
        endHandle = Handle(false).also { decor().addView(it, FrameLayout.LayoutParams(size, size)) }
        val l = android.view.ViewTreeObserver.OnScrollChangedListener { placeHandles() }
        scrollListener = l
        scroller()?.viewTreeObserver?.addOnScrollChangedListener(l)
        placeHandles()
        decor().post { placeHandles() }
    }

    private fun hideHandles() {
        startHandle?.let { decor().removeView(it) }
        endHandle?.let { decor().removeView(it) }
        startHandle = null; endHandle = null
        scrollListener?.let { l -> scroller()?.viewTreeObserver?.let { if (it.isAlive) it.removeOnScrollChangedListener(l) } }
        scrollListener = null
    }

    private fun scroller(): NestedScrollView? {
        var p = act.blocksContainer.parent
        while (p != null && p !is NestedScrollView) p = p.parent
        return p as? NestedScrollView
    }

    private val tmp = IntArray(2)

    private fun placeHandles() {
        if (!active) return
        place(startHandle ?: return, loEt, loOff)
        place(endHandle ?: return, hiEt, hiOff)
    }

    private fun place(h: Handle, et: EditText?, off: Int) {
        val layout = et?.layout
        if (et == null || layout == null || !et.isAttachedToWindow) { h.visibility = View.INVISIBLE; return }
        val o = off.coerceIn(0, layout.text.length)
        val line = layout.getLineForOffset(o)
        et.getLocationOnScreen(tmp)
        val x = tmp[0] + et.totalPaddingLeft + layout.getPrimaryHorizontal(o) - et.scrollX
        val y = tmp[1] + et.totalPaddingTop + layout.getLineBottom(line)
        decor().getLocationOnScreen(tmp)
        val sv = scroller()
        var visible = true
        if (sv != null) {
            val r = Rect(); sv.getGlobalVisibleRect(r)
            visible = (y.toInt() in r.top..r.bottom)
        }
        h.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        h.x = x - tmp[0] - h.width.coerceAtLeast(dp(28f)) / 2f
        h.y = (y - tmp[1]).toFloat()
    }

    /** Field index and offset under a screen point (nearest field vertically). */
    fun locate(rawX: Float, rawY: Float): Pair<Int, Int>? {
        val f = fields()
        if (f.isEmpty()) return null
        var best = -1; var bestD = Int.MAX_VALUE
        val loc = IntArray(2)
        f.forEachIndexed { i, et ->
            if (et.layout == null || et.height == 0) return@forEachIndexed
            et.getLocationOnScreen(loc)
            val d = when {
                rawY < loc[1] -> loc[1] - rawY.toInt()
                rawY > loc[1] + et.height -> rawY.toInt() - (loc[1] + et.height)
                else -> 0
            }
            if (d < bestD) { bestD = d; best = i }
        }
        if (best < 0) return null
        val et = f[best]
        val layout = et.layout
        et.getLocationOnScreen(loc)
        val ly = (rawY - loc[1] - et.totalPaddingTop).toInt().coerceIn(0, layout.height - 1)
        val line = layout.getLineForVertical(ly)
        val lx = (rawX - loc[0] - et.totalPaddingLeft + et.scrollX).coerceIn(0f, layout.width.toFloat())
        return best to layout.getOffsetForHorizontal(line, lx)
    }

    fun dragTo(start: Boolean, rawX: Float, rawY: Float) {
        val (i, off) = locate(rawX, rawY) ?: return
        moveEnd(start, i, off)
    }

    private fun autoScroll(rawY: Float) {
        val sv = scroller() ?: return
        val r = Rect(); sv.getGlobalVisibleRect(r)
        val zone = dp(56f)
        val step = dp(14f)
        when {
            rawY > r.bottom - zone -> sv.scrollBy(0, step)
            rawY < r.top + zone -> sv.scrollBy(0, -step)
        }
    }

    /** A touch that lands in the text area (not on a handle) ends the selection. */
    fun onTouchDown(rawX: Float, rawY: Float) {
        if (!active) return
        val r = Rect()
        for (h in listOf(startHandle, endHandle)) {
            if (h == null || h.visibility != View.VISIBLE) continue
            h.getGlobalVisibleRect(r)
            r.inset(-dp(12f), -dp(12f))
            if (r.contains(rawX.toInt(), rawY.toInt())) return
        }
        val sv = scroller() ?: return
        sv.getGlobalVisibleRect(r)
        if (r.contains(rawX.toInt(), rawY.toInt())) end()
    }
}
