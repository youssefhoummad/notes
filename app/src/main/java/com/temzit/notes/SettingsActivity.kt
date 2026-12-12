package com.temzit.notes

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : BaseActivity() {

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    private val exportTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    Markdown.export(this@SettingsActivity, Db.get(this@SettingsActivity).listNotes(null), uri)
                }
                Toast.makeText(this@SettingsActivity, if (ok) R.string.export_done else R.string.cancel, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val importTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runImport(uri)
    }

    override val contentMaxDp = 640

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<TextView>(R.id.langArabic).setOnClickListener { setLanguage(Lang.AR) }
        findViewById<TextView>(R.id.langEnglish).setOnClickListener { setLanguage(Lang.EN) }
        findViewById<TextView>(R.id.langSystem).setOnClickListener { setLanguage(Lang.SYSTEM) }
        refreshLangChips()
        findViewById<TextView>(R.id.rowWelcome).setOnClickListener {
            startActivity(Intent(this, WelcomeActivity::class.java))
        }

        findViewById<ImageButton>(R.id.btnBackSettings).setOnClickListener { finish() }
        findViewById<TextView>(R.id.themeSystem).setOnClickListener { setThemeMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM) }
        findViewById<TextView>(R.id.themeLight).setOnClickListener { setThemeMode(AppCompatDelegate.MODE_NIGHT_NO) }
        findViewById<TextView>(R.id.themeDark).setOnClickListener { setThemeMode(AppCompatDelegate.MODE_NIGHT_YES) }
        refreshThemeChips()
        buildAccentSwatches()
        buildIconSwatches()
        setupFontSlider()
        findViewById<TextView>(R.id.weight200).setOnClickListener { setWeight(200) }
        findViewById<TextView>(R.id.weight300).setOnClickListener { setWeight(300) }
        findViewById<TextView>(R.id.weight400).setOnClickListener { setWeight(400) }
        findViewById<TextView>(R.id.weight500).setOnClickListener { setWeight(500) }
        findViewById<TextView>(R.id.weight600).setOnClickListener { setWeight(600) }
        refreshWeightChips()
        findViewById<TextView>(R.id.fontSystem).setOnClickListener { setFont(FontScale.FONT_DEFAULT) }
        findViewById<TextView>(R.id.fontMono).setOnClickListener { setFont(FontScale.FONT_MONO) }
        findViewById<TextView>(R.id.fontCustom).setOnClickListener { fontFilePicker.launch(arrayOf("*/*")) }
        refreshFontChips()
        findViewById<TextView>(R.id.rowExport).setOnClickListener { exportTree.launch(null) }
        findViewById<TextView>(R.id.rowImport).setOnClickListener { importTree.launch(null) }
        findViewById<TextView>(R.id.rowBin).setOnClickListener {
            startActivity(Intent(this, BinActivity::class.java))
        }
        findViewById<TextView>(R.id.rowAbout).setOnClickListener {
            val d = AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(getString(R.string.version_line) + "\n\n" + getString(R.string.privacy_note))
                .setPositiveButton(R.string.ok, null)
                .show()
            Accent.tintDialog(d)
        }
    }

    private fun refreshLangChips() {
        val cur = Lang.pref(this)
        mapOf(R.id.langArabic to Lang.AR, R.id.langEnglish to Lang.EN, R.id.langSystem to Lang.SYSTEM)
            .forEach { (id, v) -> Accent.styleChip(findViewById(id), v == cur) }
    }

    /** Save the choice and restart on the main screen so every screen picks up the new language. */
    private fun setLanguage(lang: String) {
        if (lang == Lang.pref(this)) return
        Lang.set(this, lang)
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    private fun setThemeMode(mode: Int) {
        prefs.edit().putInt("theme", mode).apply()
        AppCompatDelegate.setDefaultNightMode(mode)
        refreshThemeChips()
    }

    private fun refreshThemeChips() {
        val mode = prefs.getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        val sel = mapOf(
            R.id.themeSystem to AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            R.id.themeLight to AppCompatDelegate.MODE_NIGHT_NO,
            R.id.themeDark to AppCompatDelegate.MODE_NIGHT_YES
        )
        sel.forEach { (id, m) ->
            val tv = findViewById<TextView>(id)
            val active = m == mode
            // selected theme chip carries the chosen accent
            Accent.styleChip(tv, active)
        }
    }

    private fun setupFontSlider() {
        val seek = findViewById<android.widget.SeekBar>(R.id.fontSeek)
        val label = findViewById<TextView>(R.id.fontPct)
        val sample = findViewById<TextView>(R.id.fontSample)
        applySliderTint(seek)
        sample.textSize = FontScale.body(this)
        FontScale.typeface(this)?.let { sample.typeface = it }
        FontScale.applyWeight(sample)
        fun applyPct(pct: Int) {
            label.text = "$pct%"
            prefs.edit().putInt("fontsize", pct).apply()
            sample.textSize = FontScale.body(this)
        }
        seek.max = FontScale.PCT_MAX - FontScale.PCT_MIN
        seek.progress = FontScale.percent(this) - FontScale.PCT_MIN
        label.text = "${FontScale.percent(this)}%"
        seek.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                applyPct(FontScale.PCT_MIN + progress)
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        // reset icon: back to the 100% default (drives the slider, which applies)
        findViewById<android.widget.ImageButton>(R.id.btnFontReset).setOnClickListener {
            seek.progress = FontScale.PCT_DEFAULT - FontScale.PCT_MIN
        }
    }

    private val fontFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            if (FontScale.setFontFile(this, uri)) {
                prefs.edit().putString("font", FontScale.FONT_FILE).apply()
                refreshFontChips()
            } else {
                Toast.makeText(this, R.string.font_file_bad, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** His request: a text weight setting with 400 / 500 / 600. */
    private fun setWeight(w: Int) {
        if (FontScale.weight(this) == w) return
        prefs.edit().putInt("fontweight", w).apply()
        refreshWeightChips()
        val sample = findViewById<TextView>(R.id.fontSample)
        FontScale.typeface(this)?.let { sample.typeface = it } ?: run { sample.typeface = android.graphics.Typeface.DEFAULT }
        FontScale.applyWeight(sample)
    }

    private fun refreshWeightChips() {
        val cur = FontScale.weight(this)
        mapOf(R.id.weight200 to 200, R.id.weight300 to 300, R.id.weight400 to 400,
            R.id.weight500 to 500, R.id.weight600 to 600)
            .forEach { (id, w) -> Accent.styleChip(findViewById(id), w == cur) }
    }

    private fun setFont(name: String) {
        prefs.edit().putString("font", name).apply()
        FontScale.clearTypefaceCache()
        refreshFontChips()
        val sample = findViewById<TextView>(R.id.fontSample)
        FontScale.typeface(this)?.let { sample.typeface = it } ?: run { sample.typeface = android.graphics.Typeface.DEFAULT }
        FontScale.applyWeight(sample)
    }

    private fun refreshFontChips() {
        val current = FontScale.fontName(this)
        val sel = mapOf(
            R.id.fontSystem to FontScale.FONT_DEFAULT,
            R.id.fontMono to FontScale.FONT_MONO,
            R.id.fontCustom to FontScale.FONT_FILE
        )
        sel.forEach { (id, f) ->
            val tv = findViewById<TextView>(id)
            val active = f == current
            // selected font chip carries the chosen accent, like the theme chips
            Accent.styleChip(tv, active)
        }
    }

    private fun runImport(uri: Uri) {
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { Markdown.import(this@SettingsActivity, uri, Db.get(this@SettingsActivity)) }
            if (count > 0) {
                Toast.makeText(this@SettingsActivity, getString(R.string.import_done, count), Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this@SettingsActivity, R.string.import_none, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applySliderTint(seek: android.widget.SeekBar) {
        val tint = ColorStateList.valueOf(Accent.current(this))
        seek.progressTintList = tint
        seek.thumbTintList = tint
    }

    private fun setAccent(name: String) {
        prefs.edit().putString("accent", name).apply()
        buildAccentSwatches()
        refreshThemeChips()
        refreshFontChips()
        applySliderTint(findViewById(R.id.fontSeek))
    }

    private fun buildAccentSwatches(): Unit =
        buildSwatchRow(findViewById(R.id.accentRow), Accent.name(this)) { setAccent(it) }

    private fun buildIconSwatches(): Unit =
        buildSwatchRow(findViewById(R.id.iconRow), IconSwitch.current(this)) {
            IconSwitch.apply(this, it)
            buildIconSwatches()
        }

    /** swatch rows on the page: plain filled circles, no names; the chosen
     *  one gets a visible ring in both light and dark mode */
    private fun buildSwatchRow(row: LinearLayout, current: String, onPick: (String) -> Unit) {
        row.removeAllViews()
        val d = resources.displayMetrics.density
        val labels = mapOf(
            Accent.ORANGE to R.string.accent_orange,
            Accent.BLUE to R.string.accent_blue,
            Accent.TURQUOISE to R.string.accent_turquoise,
            Accent.CORAL to R.string.accent_coral,
            Accent.WOOD to R.string.accent_wood,
            Accent.CHARCOAL to R.string.accent_charcoal)
        Accent.ALL.forEach { name ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val size = (40 * d).toInt()
            val swatch = View(this)
            swatch.layoutParams = LinearLayout.LayoutParams(size, size)
            val ring = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (name == current) setStroke((2.5f * d).toInt(),
                    ContextCompat.getColor(this@SettingsActivity, R.color.text_main))
            }
            val fill = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Accent.color(name))
            }
            val layers = LayerDrawable(arrayOf(ring, fill))
            val inset = (4 * d).toInt()
            layers.setLayerInset(1, inset, inset, inset, inset)
            swatch.background = layers
            swatch.contentDescription = getString(labels.getValue(name))
            col.addView(swatch)
            col.setOnClickListener { onPick(name) }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = (16 * d).toInt()
            row.addView(col, lp)
        }
    }

    companion object {
        fun applyTheme(activity: AppCompatActivity) {
            val p = activity.getSharedPreferences("settings", MODE_PRIVATE)
            AppCompatDelegate.setDefaultNightMode(p.getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM))
        }
    }
}
