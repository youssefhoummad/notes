package com.temzit.notes

import android.content.Context

/**
 * Persisting a note from the editor: stamps the update time and applies the
 * insert/update/delete decision on the shared serial writer (DbIo), so saves
 * land in the order they were asked for. Empty unsaved notes are dropped;
 * empty saved notes are deleted.
 */
object NoteSaver {
    fun save(context: Context, note: Note) {
        note.updated = System.currentTimeMillis()
        // Detach an immutable snapshot on the calling thread: the note's blocks
        // list is mutated by typing on the UI thread, so serializing it on the
        // writer thread races with editing (a CME there would crash the writer
        // and silently lose the save). blocksJson is the same format the DB
        // stores, so parseBlocks rebuilds an identical copy.
        val empty = note.isEmpty()
        val snap = Note(
            id = note.id,
            title = note.title,
            blocks = Note.parseBlocks(note.blocksJson()),
            categoryId = note.categoryId,
            created = note.created,
            updated = note.updated,
            type = note.type,
            theme = note.theme,
            pinned = note.pinned)
        DbIo.submit {
            val db = Db.get(context)
            if (empty) {
                if (snap.id != 0L) db.deleteNote(snap.id)
            } else if (snap.id == 0L) {
                // an earlier queued save of this same new note may already have
                // inserted it: update that row instead of adding a second one
                val liveId = note.id
                if (liveId != 0L) {
                    snap.id = liveId
                    db.updateNote(snap)
                } else {
                    // hands the new row id back to the live note, as before
                    note.id = db.insertNote(snap)
                }
            } else {
                db.updateNote(snap)
            }
        }
    }
}
