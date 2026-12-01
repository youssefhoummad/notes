package com.temzit.notes

import android.content.Context
import android.os.Looper
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

object TestKit {
    val app get() = RuntimeEnvironment.getApplication()

    fun reset(lang: String? = null, welcomeSeen: Boolean = true) {
        val f = Db::class.java.getDeclaredField("inst")
        f.isAccessible = true
        f.set(null, null)
        app.deleteDatabase("notes3.db")
        val e = app.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear()
        if (lang != null) e.putString("lang", lang)
        e.putBoolean("welcome_seen", welcomeSeen)
        e.commit()
    }

    fun settle(ms: Long = 1500) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun seed() {
        val db = Db.get(app)
        for (i in 1..6) {
            val n = Note(); n.title = if (i % 2 == 0) "Meeting notes $i" else "ملاحظة الاجتماع $i"
            n.blocks.add(Block.Text("Some body text for note $i. نص تجريبي للملاحظة رقم $i يمتد على أكثر من سطر."))
            db.insertNote(n)
        }
        for (i in 1..3) {
            val n = Note(); n.title = if (i == 1) "Groceries" else "قائمة $i"
            n.type = Note.TYPE_TASK
            n.blocks.add(Block.Checklist(mutableListOf(
                CheckItem("Milk", true), CheckItem("خبز", i == 2), CheckItem("Eggs", false)), Block.Checklist.KIND_CHECK))
            db.insertNote(n)
        }
        val done = Note(); done.title = "Done list"; done.type = Note.TYPE_TASK
        done.blocks.add(Block.Checklist(mutableListOf(CheckItem("Pay rent", true), CheckItem("ارسال التقرير", true)), Block.Checklist.KIND_CHECK))
        db.insertNote(done)
    }
}
