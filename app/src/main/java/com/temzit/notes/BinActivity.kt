package com.temzit.notes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The recycle bin: deleted notes and tasks wait here BIN_DAYS days, can be
 *  restored or removed for good, and are purged automatically when they age
 *  out (purge runs here and on every app start). */
class BinActivity : BaseActivity() {
    override val contentMaxDp = 640


    private lateinit var adapter: BinAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_bin)

        findViewById<ImageButton>(R.id.btnBackBin).setOnClickListener { finish() }
        val recycler = findViewById<RecyclerView>(R.id.recyclerBin)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = BinAdapter(
            onRestore = { n ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { DbIo.await { Db.get(this@BinActivity).restoreNote(n.id) } }
                    reload()
                }
            },
            onDelete = { n ->
                val d = AlertDialog.Builder(this)
                    .setMessage(R.string.delete_forever_confirm)
                    .setPositiveButton(R.string.delete) { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) {
                                DbIo.await {
                                    val db = Db.get(this@BinActivity)
                                    db.deleteNote(n.id)
                                    MediaFiles.gc(this@BinActivity, db)
                                }
                            }
                            reload()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
                Accent.tintDialog(d)
            }
        )
        recycler.adapter = adapter

        findViewById<TextView>(R.id.btnEmptyBin).setOnClickListener {
            val d = AlertDialog.Builder(this)
                .setMessage(R.string.empty_bin_confirm)
                .setPositiveButton(R.string.empty_bin) { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            DbIo.await {
                                val db = Db.get(this@BinActivity)
                                db.emptyTrash()
                                MediaFiles.gc(this@BinActivity, db)
                            }
                        }
                        reload()
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            Accent.tintDialog(d)
        }
    }

    override fun onResume() {
        super.onResume()
        findViewById<TextView>(R.id.btnEmptyBin).setTextColor(Accent.current(this))
        reload()
    }

    private fun reload() {
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                DbIo.await {
                    val db = Db.get(this@BinActivity)
                    // aged-out items disappear on their own, their media with them
                    if (db.purgeExpired() > 0) MediaFiles.gc(this@BinActivity, db)
                    db.listDeleted()
                }
            }
            adapter.submit(items)
            findViewById<TextView>(R.id.binEmpty).visibility =
                if (items.isEmpty()) View.VISIBLE else View.GONE
        }
    }
}

class BinAdapter(
    val onRestore: (Note) -> Unit,
    val onDelete: (Note) -> Unit
) : RecyclerView.Adapter<BinAdapter.VH>() {

    private val items = mutableListOf<Note>()

    fun submit(list: List<Note>) {
        items.clear(); items.addAll(list)
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.binItemTitle)
        val info: TextView = v.findViewById(R.id.binItemInfo)
        val restore: ImageButton = v.findViewById(R.id.binItemRestore)
        val delete: ImageButton = v.findViewById(R.id.binItemDelete)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_bin, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val n = items[position]
        val ctx = h.title.context
        val fallback = if (n.type == Note.TYPE_TASK) R.string.type_task else R.string.type_note
        val name = n.title.ifBlank { n.preview().lineSequence().firstOrNull()?.trim() ?: "" }
        h.title.text = name.ifBlank { ctx.getString(fallback) }
        val left = daysLeft(n.deletedAt)
        val typeName = ctx.getString(fallback)
        h.info.text = when {
            left <= 1 -> "$typeName · ${ctx.getString(R.string.bin_days_left_one)}"
            else -> "$typeName · ${ctx.getString(R.string.bin_days_left, left)}"
        }
        h.restore.setOnClickListener { onRestore(n) }
        h.delete.setOnClickListener { onDelete(n) }
    }

    companion object {
        /** Whole days until the permanent purge; at least 1 while it is still
         *  in the bin (an item with 0 days left would already be purged). */
        fun daysLeft(deletedAt: Long, now: Long = System.currentTimeMillis()): Long {
            val elapsed = (now - deletedAt) / Db.DAY_MS
            return (Db.BIN_DAYS - elapsed).coerceAtLeast(1)
        }
    }
}
