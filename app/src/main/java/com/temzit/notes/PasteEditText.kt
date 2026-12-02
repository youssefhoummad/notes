package com.temzit.notes

import android.content.Context
import android.os.Bundle
import android.util.AttributeSet
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import androidx.appcompat.widget.AppCompatEditText

/**
 * EditText that lets the editor intercept every paste path:
 *  - the floating context menu's Paste / Paste as plain text
 *  - keyboard and clipboard-chip paste, which commits text through the input
 *    connection (commitText) and images through commitContent
 * When a callback handles the content, the raw insertion is consumed.
 */
class PasteEditText @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : AppCompatEditText(context, attrs) {

    /** [committed] is the text the IME is about to insert (null for the
     *  context-menu path). Return true when the paste was handled. */
    var onPasteText: ((committed: String?) -> Boolean)? = null

    /** Called when an IME asks to delete the character before the cursor while the
     *  cursor sits at offset 0 (soft keyboards use deleteSurroundingText, which
     *  produces no key event). Return true when the editor handled it. */
    var onBackspaceAtStart: (() -> Boolean)? = null

    /** Return true when the content URI was handled (e.g. imported as image). */
    var onPasteUri: ((uri: android.net.Uri) -> Boolean)? = null

    /** Selection that can span blocks (Select All and the "extend" menu item). */
    var cross: CrossSelection? = null

    init {
        setCustomSelectionActionModeCallback(object : android.view.ActionMode.Callback {
            override fun onCreateActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                menu.add(0, EXTEND_ID, 100, R.string.extend_selection)
                return true
            }
            override fun onPrepareActionMode(mode: android.view.ActionMode, menu: android.view.Menu): Boolean {
                // only offered with a real selection and when the editor wired it up
                menu.findItem(EXTEND_ID)?.isVisible = cross != null && hasSelection()
                return true
            }
            override fun onActionItemClicked(mode: android.view.ActionMode, item: android.view.MenuItem): Boolean {
                if (item.itemId != EXTEND_ID) return false
                val c = cross ?: return false
                mode.finish()
                c.extendFrom(this@PasteEditText)
                return true
            }
            override fun onDestroyActionMode(mode: android.view.ActionMode) {}
        })
    }

    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id == android.R.id.selectAll) {
            val c = cross
            if (c != null) { c.selectAll(); return true }
        }
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            if (onPasteText?.invoke(null) == true) return true
        }
        return super.onTextContextMenuItem(id)
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // a multi-character commit MIGHT be a paste; the editor decides
                // WITHOUT reading the clipboard (Android 12+ toasts on every read)
                if (text != null && text.length > 1 && onPasteText?.invoke(text.toString()) == true) return true
                return super.commitText(text, newCursorPosition)
            }

            private fun atStart() = selectionStart == 0 && selectionEnd == 0

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0 && atStart() && onBackspaceAtStart?.invoke() == true) return true
                return super.deleteSurroundingText(beforeLength, afterLength)
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength > 0 && atStart() && onBackspaceAtStart?.invoke() == true) return true
                return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
            }

            override fun commitContent(inputContentInfo: InputContentInfo, flags: Int, opts: Bundle?): Boolean {
                val uri = inputContentInfo.contentUri
                val cb = onPasteUri
                if (cb != null) {
                    var granted = false
                    try {
                        inputContentInfo.requestPermission()
                        granted = true
                    } catch (_: Exception) {}
                    try {
                        if (cb.invoke(uri)) return true
                    } finally {
                        if (granted) try { inputContentInfo.releasePermission() } catch (_: Exception) {}
                    }
                }
                return super.commitContent(inputContentInfo, flags, opts)
            }
        }
    }

    private companion object { const val EXTEND_ID = 0x7e57 }
}
