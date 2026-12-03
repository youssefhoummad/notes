package com.temzit.notes

import android.content.Intent
import android.view.View
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguageTest {
    @Before fun setUp() = TestKit.reset()

    private fun main(lang: String?): MainActivity {
        TestKit.reset(lang)
        return Robolectric.buildActivity(MainActivity::class.java).create().start().resume().get()
    }

    @Test fun defaultIsArabicRtl() {
        val a = main(null)
        assertEquals("ar", a.resources.configuration.locales[0].language)
        assertEquals(View.LAYOUT_DIRECTION_RTL, a.resources.configuration.layoutDirection)
        assertEquals("ملاحظات", a.findViewById<TextView>(R.id.screenTitle).text.toString())
        assertEquals(Lang.AR, Lang.pref(a))
    }

    @Test fun englishIsLtrOnEveryScreen() {
        TestKit.reset(Lang.EN)
        val classes = listOf(MainActivity::class.java, SettingsActivity::class.java,
            CategoriesActivity::class.java, BinActivity::class.java, WelcomeActivity::class.java)
        for (c in classes) {
            val a = Robolectric.buildActivity(c).create().start().resume().get()
            assertEquals(c.simpleName, "en", a.resources.configuration.locales[0].language)
            assertEquals(c.simpleName, View.LAYOUT_DIRECTION_LTR, a.resources.configuration.layoutDirection)
        }
    }

    @Test fun englishMainShowsEnglishText() {
        val a = main(Lang.EN)
        assertEquals("Notes", a.findViewById<TextView>(R.id.screenTitle).text.toString())
        assertEquals("Tasks", a.findViewById<TextView>(R.id.tabTasksLabel).text.toString())
    }

    @Test fun headerMirrorsBetweenLanguages() {
        fun xs(lang: String): Pair<Int, Int> {
            val a = main(lang)
            val v = a.window.decorView
            v.layoutDirection = a.resources.configuration.layoutDirection
            v.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 1080, 1920)
            fun x(v: View): Int { var s = 0; var c: View? = v; while (c != null) { s += c.left; c = c.parent as? View }; return s }
            return x(a.findViewById(R.id.screenTitle)) to x(a.findViewById(R.id.btnSettings))
        }
        val (arT, arS) = xs(Lang.AR); val (enT, enS) = xs(Lang.EN)
        assertTrue("Arabic: title right of settings $arT $arS", arT > arS)
        assertTrue("English: title left of settings $enT $enS", enT < enS)
    }

    @Test fun settingsChipSwitchesAndRestarts() {
        TestKit.reset(Lang.AR)
        val a = Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().get()
        a.findViewById<View>(R.id.langEnglish).performClick()
        assertEquals(Lang.EN, Lang.pref(a))
        val next = shadowOf(a).nextStartedActivity
        assertEquals(MainActivity::class.java.name, next.component!!.className)
        assertTrue(next.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(a.isFinishing)
    }

    @Test fun currentLanguageChipDoesNothing() {
        TestKit.reset(Lang.EN)
        val a = Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().get()
        a.findViewById<View>(R.id.langEnglish).performClick()
        assertNull(shadowOf(a).nextStartedActivity)
        assertFalse(a.isFinishing)
    }

    @Test fun systemChoiceFollowsDeviceLocale() {
        TestKit.reset(Lang.SYSTEM)
        assertEquals("en", Lang.locale(TestKit.app).language)
    }

    @Test fun arabicLocaleKeepsWesternDigits() {
        TestKit.reset(Lang.AR)
        assertEquals("30", String.format(Lang.locale(TestKit.app), "%d", 30))
    }

    @Test fun datesFollowLanguage() {
        TestKit.reset(Lang.EN)
        val en = Robolectric.buildActivity(SettingsActivity::class.java).create().get()
        val ts = System.currentTimeMillis() - 5L * 24 * 3600 * 1000
        val s = Fmt.card(en, ts)
        assertTrue(s, s.matches(Regex("\\d{1,2} [A-Z][a-z]{2}")))
        assertTrue(Fmt.card(en, System.currentTimeMillis()).matches(Regex("\\d{1,2}:\\d{2} (AM|PM)")))
        TestKit.reset(Lang.AR)
        val ar = Robolectric.buildActivity(SettingsActivity::class.java).create().get()
        assertTrue(Fmt.card(ar, ts).contains(Regex("[\\u0600-\\u06FF]")))
        assertTrue(Fmt.card(ar, System.currentTimeMillis()).contains(Regex("[صم]")))
    }

    @Test fun stringKeysAndPlaceholdersMatch() {
        fun parse(p: String): Map<String, String> {
            val txt = File(p).readText()
            return Regex("<string name=\"([a-z_0-9]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
                .findAll(txt).associate { it.groupValues[1] to it.groupValues[2] }
        }
        val en = parse("src/main/res/values/strings.xml"); val ar = parse("src/main/res/values-ar/strings.xml")
        assertEquals(en.keys, ar.keys)
        val ph = Regex("%\\d\\$[sd]")
        for (k in en.keys) assertEquals("placeholders of $k", ph.findAll(en[k]!!).map { it.value }.sorted().toList(), ph.findAll(ar[k]!!).map { it.value }.sorted().toList())
        for (f in listOf("values", "values-ar")) assertEquals(12, Regex("<item>").findAll(
            File("src/main/res/$f/strings.xml").readText().substringAfter("name=\"months\"").substringBefore("</string-array>")).count())
    }

    @Test fun noArabicInEnglishFileExceptNativeNames() {
        File("src/main/res/values/strings.xml").readLines()
            .filter { !it.contains("app_name") && !it.contains("lang_arabic") }
            .forEach { assertFalse("Arabic in English strings: $it", it.contains(Regex("[\\u0600-\\u06FF]"))) }
    }

    @Test fun noLatinSentencesInArabicFileExceptNames() {
        File("src/main/res/values-ar/strings.xml").readLines()
            .filter { it.contains("<string ") && !it.contains("lang_english") && !it.contains("translatable") }
            .forEach { l ->
                val body = l.substringAfter(">").substringBefore("</")
                val words = Regex("[A-Za-z]{4,}").findAll(body).map { it.value }.filter { it != "Markdown" }.toList()
                assertTrue("Latin words in Arabic string: $l -> $words", words.isEmpty())
            }
    }

    @Test fun noHardcodedArabicInCode() {
        File("src/main/java").walkTopDown().filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, l ->
                val code = l.substringBefore("//").trim()
                if (code.startsWith("*") || code.startsWith("/*")) return@forEachIndexed
                if (f.name == "Markdown.kt" && code.contains("audioLabel")) return@forEachIndexed
                assertFalse("${f.name}:${i + 1} hardcoded Arabic: $l", code.contains(Regex("\"[^\"]*[\\u0600-\\u06FF][^\"]*\"")))
            }
        }
    }

    @Test fun editorFollowsUiDirection() {
        for ((lang, dir) in listOf(Lang.AR to View.LAYOUT_DIRECTION_RTL, Lang.EN to View.LAYOUT_DIRECTION_LTR)) {
            TestKit.reset(lang)
            val a = Robolectric.buildActivity(SurfaceEditorActivity::class.java).create().get()
            assertNotNull(a.findViewById<View>(R.id.editTitle))
            assertEquals(lang, dir, a.resources.configuration.layoutDirection)
        }
    }
}
