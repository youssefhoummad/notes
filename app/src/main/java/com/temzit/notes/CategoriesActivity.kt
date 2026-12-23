package com.temzit.notes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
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

class CategoriesActivity : BaseActivity() {
    override val contentMaxDp = 640


    private lateinit var adapter: CatAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_categories)

        findViewById<ImageButton>(R.id.btnBackCats).setOnClickListener { finish() }
        val recycler = findViewById<RecyclerView>(R.id.recyclerCats)
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = CatAdapter(
            // write first, then reload: a parallel reload can read the list
            // before the change lands and show the stale name/count
            onRename = { id, old -> nameDialog(getString(R.string.rename), old) { name ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { DbIo.await { Db.get(this@CategoriesActivity).renameCategory(id, name) } }
                    reload()
                }
            } },
            onDelete = { id, _ ->
                val d = AlertDialog.Builder(this)
                    .setMessage(R.string.delete_category_confirm)
                    .setPositiveButton(R.string.delete) { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { DbIo.await { Db.get(this@CategoriesActivity).deleteCategory(id) } }
                            reload()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
                Accent.tintDialog(d)
            }
        )
        recycler.adapter = adapter

        findViewById<TextView>(R.id.btnAddCat).setOnClickListener {
            nameDialog(getString(R.string.add_category), "") { name ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { DbIo.await { Db.get(this@CategoriesActivity).addCategory(name) } }
                    reload()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // follows the chosen accent, refreshed on every return to this screen
        findViewById<TextView>(R.id.btnAddCat).setTextColor(Accent.current(this))
        reload()
    }

    private fun reload() {
        lifecycleScope.launch {
            val (cats, counts) = withContext(Dispatchers.IO) {
                DbIo.await {
                    val db = Db.get(this@CategoriesActivity)
                    db.categories() to db.categoryCounts()
                }
            }
            adapter.submit(cats, counts)
        }
    }

    private fun nameDialog(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this)
        input.setText(initial)
        input.setPadding(48, 32, 48, 32)
        val d = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton(R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) onOk(name)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        Accent.tintDialog(d)
    }

    class CatAdapter(
        private val onRename: (Long, String) -> Unit,
        private val onDelete: (Long, String) -> Unit
    ) : RecyclerView.Adapter<CatAdapter.VH>() {

        private val items = mutableListOf<Pair<Long, String>>()
        private var counts: Map<Long, Int> = emptyMap()

        fun submit(list: List<Pair<Long, String>>, c: Map<Long, Int>) {
            items.clear(); items.addAll(list); counts = c
            notifyDataSetChanged()
        }

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val name: TextView = v.findViewById(R.id.catName)
            val count: TextView = v.findViewById(R.id.catCount)
            val rename: ImageButton = v.findViewById(R.id.catRename)
            val delete: ImageButton = v.findViewById(R.id.catDelete)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val (id, name) = items[position]
            h.name.text = name
            h.count.text = (counts[id] ?: 0).toString()
            h.rename.setOnClickListener { onRename(id, name) }
            h.delete.setOnClickListener { onDelete(id, name) }
        }
    }
}
