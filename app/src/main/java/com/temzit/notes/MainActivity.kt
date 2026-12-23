package com.temzit.notes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.google.android.material.floatingactionbutton.FloatingActionButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : BaseActivity() {

    private var modeTasks = false
    private var listMode = false
    private var searching = false
    private var query = ""
    private var filterCat: Long? = null // null = all, 0 = uncategorized, else category id
    private var categories: List<Pair<Long, String>> = emptyList()

    private lateinit var recycler: RecyclerView
    private lateinit var notesAdapter: NotesAdapter
    private lateinit var tasksAdapter: TasksAdapter
    private lateinit var emptyView: TextView
    private lateinit var screenTitle: TextView
    private lateinit var chipsRow: LinearLayout
    private lateinit var chipsScroll: View
    private lateinit var staggered: StaggeredGridLayoutManager
    private lateinit var linear: LinearLayoutManager
    private lateinit var bottomRow: View
    private lateinit var selectionBar: View
    private lateinit var selCount: TextView
    private lateinit var fab: FloatingActionButton

    private lateinit var taskGrid: StaggeredGridLayoutManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // first normal launch: show the welcome once (never over a share/selection intake)
        if (savedInstanceState == null && !WelcomeActivity.seen(this) &&
            intent?.action != Intent.ACTION_SEND && intent?.action != "android.intent.action.PROCESS_TEXT") {
            startActivity(Intent(this, WelcomeActivity::class.java))
        }
        setContentView(R.layout.activity_main)
        // edge to edge: the list is drawn to the very bottom of the screen, under
        // the floating bar and under the system navigation area, with nothing
        // standing between them
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        // recreation (process death, theme flip) must not reset the screen:
        // bring back the tab, category filter and search state
        val restoreSearching = savedInstanceState?.getBoolean("searching", false) ?: false
        if (savedInstanceState != null) {
            modeTasks = savedInstanceState.getBoolean("modeTasks", false)
            if (savedInstanceState.containsKey("filterCat")) {
                filterCat = savedInstanceState.getLong("filterCat")
            }
            query = savedInstanceState.getString("query") ?: ""
        }

        // collect orphaned media at startup (crash/interrupted save leftovers);
        // gc never touches files younger than 10 minutes
        lifecycleScope.launch(Dispatchers.IO) {
            DbIo.await { MediaFiles.gc(this@MainActivity, Db.get(this@MainActivity)) }
        }

        recycler = findViewById(R.id.recycler)
        emptyView = findViewById(R.id.emptyView)
        screenTitle = findViewById(R.id.screenTitle)
        chipsRow = findViewById(R.id.chipsRow)
        chipsScroll = findViewById(R.id.chipsScroll)
        bottomRow = findViewById(R.id.bottomRow)
        selectionBar = findViewById(R.id.selectionBar)
        selCount = findViewById(R.id.selCount)
        fab = findViewById(R.id.fab)

        staggered = StaggeredGridLayoutManager(currentColumns(), StaggeredGridLayoutManager.VERTICAL)
        taskGrid = StaggeredGridLayoutManager(Responsive.taskColumns(resources.configuration.screenWidthDp), StaggeredGridLayoutManager.VERTICAL)
        applyBottomWidth()
        linear = LinearLayoutManager(this)

        listMode = ViewMode.isList(this)
        notesAdapter = NotesAdapter(
            onOpen = { openEditor(it.id) },
            onSelectionChange = { count -> onSelectionChange(count) }
        )
        notesAdapter.listMode = listMode
        tasksAdapter = TasksAdapter(
            onToggleItem = { note ->
                // save first, then reload: a fully-checked task sinks to the bottom
                note.updated = System.currentTimeMillis()
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { DbIo.await { Db.get(this@MainActivity).updateNote(note) } }
                    reload()
                }
            },
            onOpen = { openEditor(it.id) },
            onDelete = { confirmDeleteTask(it) }
        )

        recycler.layoutManager = staggered
        recycler.adapter = notesAdapter
        tasksAdapter.attachTo(recycler)

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnFolders).setOnClickListener {
            startActivity(Intent(this, CategoriesActivity::class.java))
        }
        findViewById<ImageButton>(R.id.btnSearch).setOnClickListener { enterSearch() }
        findViewById<ImageButton>(R.id.btnSearchBack).setOnClickListener { exitSearch() }
        findViewById<EditText>(R.id.searchInput).doAfterTextChanged {
            query = it?.toString() ?: ""
            reload()
        }
        findViewById<View>(R.id.tabNotes).setOnClickListener { setMode(false) }
        findViewById<View>(R.id.tabTasks).setOnClickListener { setMode(true) }
        fab.setOnClickListener { createNote() }
        applyFabAccent()
        // v48: one-time remap of stored note themes onto the new palette
        lifecycleScope.launch(Dispatchers.IO) {
            DbIo.await { Db.get(this@MainActivity).migrateThemesV2(this@MainActivity) }
        }
        // bin housekeeping on every cold start: purge items past their 30 days
        lifecycleScope.launch(Dispatchers.IO) {
            DbIo.await {
                val db = Db.get(this@MainActivity)
                if (db.purgeExpired() > 0) MediaFiles.gc(this@MainActivity, db)
            }
        }

        findViewById<ImageButton>(R.id.btnSelClose).setOnClickListener { notesAdapter.clearSelection() }
        findViewById<ImageButton>(R.id.btnSelMove).setOnClickListener { moveSelected() }
        findViewById<ImageButton>(R.id.btnSelShare).setOnClickListener { shareSelected() }
        findViewById<ImageButton>(R.id.btnSelPin).setOnClickListener { pinSelected() }
        findViewById<ImageButton>(R.id.btnSelDelete).setOnClickListener { confirmDeleteSelected() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (notesAdapter.selecting) {
                    notesAdapter.clearSelection()
                } else if (searching) {
                    exitSearch()
                } else {
                    // hand this one press to the system, then keep watching the
                    // next: a callback left disabled for good would never cancel
                    // a later selection (his rule: back cancels a selection)
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        applySystemInsets()

        setMode(modeTasks)
        if (restoreSearching) {
            enterSearch(showKeyboard = false)
            findViewById<EditText>(R.id.searchInput).setText(query)
        }
        // shared text from another app: only on a fresh start, never again on
        // recreation (process restore would otherwise duplicate the note)
        if (savedInstanceState == null) handleShareIntent(intent)
    }

    /** Share sheet (ACTION_SEND) and the text-selection menu (PROCESS_TEXT):
     *  the shared text becomes a new note and opens in the editor; an
     *  EXTRA_SUBJECT, when the sending app sets one, becomes the title. */
    private fun handleShareIntent(i: Intent?) {
        if (i == null) return
        val isSend = i.action == Intent.ACTION_SEND && i.type?.startsWith("text/") == true
        val isProcess = i.action == "android.intent.action.PROCESS_TEXT"
        if (!isSend && !isProcess) return
        val text = (i.getStringExtra(Intent.EXTRA_PROCESS_TEXT)
            ?: i.getStringExtra(Intent.EXTRA_TEXT))?.trim() ?: return
        if (text.isEmpty()) return
        val subject = i.getStringExtra(Intent.EXTRA_SUBJECT)?.trim() ?: ""
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                DbIo.await {
                    val n = Note()
                    n.title = subject
                    n.blocks.add(Block.Text(text))
                    // like a manual create: a selected category chip applies
                    if (filterCat != null) n.categoryId = filterCat!!
                    Db.get(this@MainActivity).insertNote(n)
                    n.id
                }
            }
            openEditor(id, isNew = true)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("modeTasks", modeTasks)
        filterCat?.let { outState.putLong("filterCat", it) }
        outState.putBoolean("searching", searching)
        outState.putString("query", query)
    }

    override fun onResume() {
        super.onResume()
        applyViewMode()
        applyFabAccent()
        // rebuild chips on every resume: an accent change in settings must
        // re-tint them even when the category list itself is unchanged
        buildChips()
        reload()
    }

    // ---------- selection mode ----------

    private fun onSelectionChange(count: Int) {
        if (count > 0) {
            bottomRow.visibility = View.GONE
            selectionBar.visibility = View.VISIBLE
            selCount.text = getString(R.string.selected_count, count)
        } else {
            selectionBar.visibility = View.GONE
            bottomRow.visibility = View.VISIBLE
        }
    }

    private fun moveSelected() {
        val targets = notesAdapter.selectedNotes()
        if (targets.isEmpty()) return
        val names = mutableListOf(getString(R.string.chip_uncategorized))
        names.addAll(categories.map { it.second })
        val d = AlertDialog.Builder(this)
            .setTitle(R.string.move_to_category)
            .setItems(names.toTypedArray()) { _, which ->
                val catId = if (which == 0) 0L else categories[which - 1].first
                // write first, THEN reload: a parallel reload can read the list
                // before the move lands and snap it back to the old category
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        DbIo.await {
                            val db = Db.get(this@MainActivity)
                            targets.forEach {
                                it.categoryId = catId
                                it.updated = System.currentTimeMillis()
                                db.updateNote(it)
                            }
                        }
                    }
                    notesAdapter.clearSelection()
                    reload()
                }
            }
            .show()
        Accent.tintDialog(d)
    }

    /** His request: the multi-select bar pins (or unpins) the selected notes,
     *  the same rule as the note menu. */
    private fun pinSelected() {
        val targets = notesAdapter.selectedNotes()
        if (targets.isEmpty()) return
        lifecycleScope.launch {
            val pinned = withContext(Dispatchers.IO) {
                DbIo.await { NotePins.apply(Db.get(this@MainActivity), targets) }
            }
            notesAdapter.clearSelection()
            reload()
            Toast.makeText(this@MainActivity,
                if (pinned) R.string.pin_done else R.string.unpin_done, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareSelected() {
        val targets = notesAdapter.selectedNotes()
        if (targets.isEmpty()) return
        val md = targets.joinToString("\n\n---\n\n") { Markdown.toMarkdown(it).trim() }
        val i = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, md)
        }
        startActivity(Intent.createChooser(i, getString(R.string.share_markdown)))
    }

    private fun confirmDeleteSelected() {
        val targets = notesAdapter.selectedNotes()
        if (targets.isEmpty()) return
        val d = AlertDialog.Builder(this)
            .setMessage(getString(R.string.delete_notes_confirm, targets.size))
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        DbIo.await {
                            val db = Db.get(this@MainActivity)
                            targets.forEach { db.trashNote(it.id) }
                        }
                    }
                    notesAdapter.clearSelection()
                    reload()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
        Accent.tintDialog(d)
    }

    // ---------- tabs & list ----------

    // ---------- search ----------

    private fun enterSearch(showKeyboard: Boolean = true) {
        searching = true
        findViewById<View>(R.id.titleRow).visibility = View.GONE
        findViewById<View>(R.id.searchRow).visibility = View.VISIBLE
        if (!showKeyboard) return // state restore: show the bar, not the IME
        val input = findViewById<EditText>(R.id.searchInput)
        input.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        input.post { imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun exitSearch() {
        if (!searching) return
        searching = false
        query = ""
        findViewById<EditText>(R.id.searchInput).setText("")
        findViewById<View>(R.id.searchRow).visibility = View.GONE
        findViewById<View>(R.id.titleRow).visibility = View.VISIBLE
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(findViewById<View>(R.id.searchRow).windowToken, 0)
        reload()
    }

    private fun setMode(tasks: Boolean) {
        exitSearch()
        modeTasks = tasks
        screenTitle.text = getString(if (tasks) R.string.tab_tasks else R.string.tab_notes)
        chipsScroll.visibility = if (tasks) View.GONE else View.VISIBLE
        styleTab(findViewById(R.id.tabTasksIcon), findViewById(R.id.tabTasksLabel), tasks,
            R.drawable.ic_tasks_tab, R.drawable.ic_tasks_tab_filled)
        styleTab(findViewById(R.id.tabNotesIcon), findViewById(R.id.tabNotesLabel), !tasks,
            R.drawable.ic_notes_tab, R.drawable.ic_notes_tab_filled)
        recycler.layoutManager = when {
            tasks -> if (Responsive.isTablet(this)) taskGrid else linear
            listMode -> linear
            else -> staggered
        }
        recycler.adapter = if (tasks) tasksAdapter else notesAdapter
        reload()
    }

    internal fun currentColumns(): Int = Responsive.noteColumns(resources.configuration.screenWidthDp)

    /** Status-bar room at the top, navigation-bar room under the floating row,
     *  and the list itself drawn all the way down behind both. */
    private fun applySystemInsets() {
        val column = findViewById<View>(R.id.contentColumn)
        val barBottom = bottomRow.paddingBottom
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(
            findViewById<View>(android.R.id.content)) { _, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            column.setPadding(0, bars.top, 0, 0)
            bottomRow.setPaddingRelative(
                bottomRow.paddingStart, bottomRow.paddingTop, bottomRow.paddingEnd, barBottom + bars.bottom)
            insets
        }
    }

    /** Pick up a display-mode change made in Settings. */
    private fun applyViewMode() {
        val list = ViewMode.isList(this)
        if (list == listMode) return
        listMode = list
        notesAdapter.listMode = list
        if (!modeTasks) recycler.layoutManager = if (list) linear else staggered
        notesAdapter.notifyDataSetChanged()
    }

    override fun onSizeChanged() {
        staggered.spanCount = currentColumns()
        taskGrid.spanCount = Responsive.taskColumns(resources.configuration.screenWidthDp)
        applyBottomWidth()
        recycler.requestLayout()
    }

    /** Wide screens: keep the floating bottom row a phone-sized column, centred. */
    private fun applyBottomWidth() {
        val pad = Responsive.sidePadding(this, 560)
        val base = (16 * resources.displayMetrics.density).toInt()
        bottomRow.setPaddingRelative(base + pad, bottomRow.paddingTop, base + pad, bottomRow.paddingBottom)
    }

    private fun styleTab(icon: ImageView, label: TextView, selected: Boolean, outline: Int, filled: Int) {
        // selected state = the icon itself becomes filled, no background square
        icon.background = null
        icon.setImageResource(if (selected) filled else outline)
        icon.setColorFilter(ContextCompat.getColor(this,
            if (selected) R.color.text_main else R.color.text_secondary))
        label.setTextColor(ContextCompat.getColor(this,
            if (selected) R.color.text_main else R.color.text_secondary))
        label.setTypeface(null, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
    }

    private fun reload() {
        lifecycleScope.launch {
            // queued behind any save still in flight, so the list never shows
            // the state from before the note that was just edited
            val state = withContext(Dispatchers.IO) {
                DbIo.await {
                    val db = Db.get(this@MainActivity)
                    val cats = db.categories()
                    // a category deleted while it was the active filter must not
                    // leave the list filtered by an id that no longer exists:
                    // an empty screen with no chip selected
                    val asked = filterCat
                    val effective = if (asked != null && asked != 0L &&
                        cats.none { it.first == asked }) null else asked
                    ListState(cats, db.listNotes(effective, Note.TYPE_NOTE), db.taskNotes(), effective)
                }
            }
            val cats = state.categories
            val notes = state.notes
            val tasks = state.tasks
            if (state.filter != filterCat) filterCat = state.filter
            if (cats != categories) {
                categories = cats
                buildChips(scrollToStart = true)
            }
            val q = query.trim()
            if (modeTasks) {
                // open tasks first, fully-checked ones sink to the bottom
                val shown = if (q.isEmpty()) tasks else tasks.filter { NoteSearch.matches(it, q) }
                tasksAdapter.submit(shown.sortedWith(compareBy({ it.isComplete() }, { -it.updated })))
                emptyView.text = getString(if (q.isEmpty()) R.string.empty_tasks else R.string.search_no_results)
                emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            } else {
                val shown = if (q.isEmpty()) notes else notes.filter { NoteSearch.matches(it, q) }
                // his rule: a pinned note stays at the top of the notes list
                notesAdapter.submit(if (q.isEmpty()) NoteOrder.pinnedFirst(shown) else shown)
                emptyView.text = getString(if (q.isEmpty()) R.string.empty_notes else R.string.search_no_results)
                emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun buildChips(scrollToStart: Boolean = false) {
        chipsRow.removeAllViews()
        addChip(null, getString(R.string.chip_all))
        categories.forEach { (id, name) -> addChip(id, name) }
        addChip(0L, getString(R.string.chip_uncategorized))
        if (scrollToStart) {
            // some devices open the scroller at the wrong (end) edge in RTL, which
            // hides الكل; double-post so layout is done, then jump to the start edge
            chipsScroll.post {
                chipsScroll.post {
                    val rtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                    (chipsScroll as? android.widget.HorizontalScrollView)?.fullScroll(
                        if (rtl) View.FOCUS_RIGHT else View.FOCUS_LEFT)
                }
            }
        }
    }

    private fun applyFabAccent() {
        fab.backgroundTintList = android.content.res.ColorStateList.valueOf(Accent.current(this))
        fab.imageTintList = android.content.res.ColorStateList.valueOf(Accent.onAccent(this))
    }

    private fun addChip(id: Long?, name: String) {
        val tv = TextView(this)
        tv.text = name
        tv.textSize = 13.5f
        val p = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        p.marginStart = 0; p.marginEnd = dp(8); p.topMargin = dp(4); p.bottomMargin = dp(4)
        tv.layoutParams = p
        tv.setPadding(dp(16), dp(8), dp(16), dp(8))
        val sel = filterCat == id
        // selected category chip carries the chosen accent
        Accent.styleChip(tv, sel)
        tv.setOnClickListener {
            filterCat = id
            buildChips()
            reload()
        }
        chipsRow.addView(tv)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun createNote() {
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                DbIo.await {
                    val n = Note()
                    if (modeTasks) {
                        n.type = Note.TYPE_TASK
                        n.blocks.add(Block.Checklist(mutableListOf(CheckItem("", false))))
                    } else if (filterCat != null) {
                        // a note created while a category chip is selected starts in it
                        n.categoryId = filterCat!!
                    }
                    Db.get(this@MainActivity).insertNote(n)
                    n.id
                }
            }
            openEditor(id, isNew = true)
        }
    }

    private fun openEditor(id: Long, isNew: Boolean = false) {
        startActivity(Intent(this, SurfaceEditorActivity::class.java)
            .putExtra("note_id", id).putExtra("is_new", isNew))
    }

    /** One read of everything the list screen shows, taken on the writer
     *  thread so it can never straddle a save. */
    private class ListState(
        val categories: List<Pair<Long, String>>,
        val notes: List<Note>,
        val tasks: List<Note>,
        val filter: Long?
    )

    private fun confirmDeleteTask(note: Note) {
        val d = AlertDialog.Builder(this)
            .setMessage(R.string.delete_note_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        DbIo.await { Db.get(this@MainActivity).trashNote(note.id) }
                    }
                    reload()
                }
            }
            .setNegativeButton(R.string.cancel) { _, _ -> reload() }
            .setOnCancelListener { reload() }
            .show()
        Accent.tintDialog(d)
    }
}
