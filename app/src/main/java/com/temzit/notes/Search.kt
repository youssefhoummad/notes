package com.temzit.notes

/** In-memory search over the title and every piece of text inside the blocks. */
object NoteSearch {
    fun matches(note: Note, query: String): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        if (note.title.lowercase().contains(q)) return true
        return note.blocks.any { block ->
            when (block) {
                is Block.Text -> block.text.lowercase().contains(q)
                is Block.Checklist -> block.items.any { it.text.lowercase().contains(q) }
                else -> false
            }
        }
    }
}
