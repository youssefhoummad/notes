package com.temzit.notes

/** Undo/redo stacks of (title, blocksJson) snapshots. UI debounce stays in the caller. */
class UndoManager(private val cap: Int = 100) {
    private val undoStack = ArrayDeque<Pair<String, String>>()
    private val redoStack = ArrayDeque<Pair<String, String>>()

    fun push(s: Pair<String, String>) {
        if (undoStack.lastOrNull() == s) return
        undoStack.addLast(s)
        if (undoStack.size > cap) undoStack.removeFirst()
        redoStack.clear()
    }

    fun canUndo() = undoStack.isNotEmpty()
    fun canRedo() = redoStack.isNotEmpty()

    /** Pops the state to restore, skipping a duplicate of [current]. */
    fun undo(current: Pair<String, String>): Pair<String, String>? {
        if (undoStack.isEmpty()) return null
        var s = undoStack.removeLast()
        if (s == current) {
            if (undoStack.isEmpty()) {
                undoStack.addLast(s)
                return null
            }
            s = undoStack.removeLast()
        }
        redoStack.addLast(current)
        return s
    }

    /** Pops the state to restore; records [current] for undo when it differs. */
    fun redo(current: Pair<String, String>): Pair<String, String>? {
        if (redoStack.isEmpty()) return null
        val s = redoStack.removeLast()
        if (s != current) undoStack.addLast(current)
        return s
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }
}
