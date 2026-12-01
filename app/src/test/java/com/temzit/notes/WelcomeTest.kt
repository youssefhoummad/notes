package com.temzit.notes

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WelcomeTest {
    private fun welcome(lang: String) = run {
        TestKit.reset(lang, welcomeSeen = false)
        Robolectric.buildActivity(WelcomeActivity::class.java).create().start().resume()
    }
    private fun title(a: WelcomeActivity) = a.findViewById<TextView>(R.id.welcomeTitle).text.toString()
    private fun btn(a: WelcomeActivity) = a.findViewById<TextView>(R.id.welcomeNext).text.toString()
    private fun seen() = TestKit.app.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("welcome_seen", false)

    @Test fun firstLaunchShowsWelcomeOnce() {
        TestKit.reset(Lang.EN, welcomeSeen = false)
        val m = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertEquals(WelcomeActivity::class.java.name, shadowOf(m).nextStartedActivity.component!!.className)
        WelcomeActivity.markSeen(TestKit.app)
        val m2 = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertNull(shadowOf(m2).nextStartedActivity)
    }

    @Test fun shareIntakeIsNotInterrupted() {
        TestKit.reset(Lang.EN, welcomeSeen = false)
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "hello")
        val m = Robolectric.buildActivity(MainActivity::class.java, i).create().get()
        val started = generateSequence { shadowOf(m).nextStartedActivity }.toList()
        assertTrue(started.none { it.component?.className == WelcomeActivity::class.java.name })
    }

    @Test fun recreationDoesNotReopenWelcome() {
        TestKit.reset(Lang.EN, welcomeSeen = false)
        val c = Robolectric.buildActivity(MainActivity::class.java).create()
        shadowOf(c.get()).nextStartedActivity
        c.recreate()
        assertNull(shadowOf(c.get()).nextStartedActivity)
    }

    @Test fun englishWalkThrough() {
        val a = welcome(Lang.EN).get()
        assertEquals("Write freely", title(a)); assertEquals("Next", btn(a))
        assertEquals(View.VISIBLE, a.findViewById<View>(R.id.welcomeSkip).visibility)
        assertEquals(4, a.findViewById<LinearLayout>(R.id.welcomeDots).childCount)
        a.findViewById<View>(R.id.welcomeNext).performClick(); assertEquals("Tasks with checklists", title(a))
        a.findViewById<View>(R.id.welcomeNext).performClick(); assertEquals("Images, drawings and voice", title(a))
        a.findViewById<View>(R.id.welcomeNext).performClick()
        assertEquals("Your data stays yours", title(a)); assertEquals("Get started", btn(a))
        assertNotEquals(View.VISIBLE, a.findViewById<View>(R.id.welcomeSkip).visibility)
        assertFalse(seen())
        a.findViewById<View>(R.id.welcomeNext).performClick()
        assertTrue(seen()); assertTrue(a.isFinishing)
    }

    @Test fun arabicWalkThrough() {
        val a = welcome(Lang.AR).get()
        assertEquals("اكتب بحرية", title(a)); assertEquals("التالي", btn(a))
        repeat(3) { a.findViewById<View>(R.id.welcomeNext).performClick() }
        assertEquals("ابدأ", btn(a))
    }

    @Test fun skipRecordsAndCloses() {
        val a = welcome(Lang.EN).get()
        a.findViewById<View>(R.id.welcomeSkip).performClick()
        assertTrue(seen()); assertTrue(a.isFinishing)
    }

    @Test fun backGoesToPreviousPageThenCloses() {
        val a = welcome(Lang.EN).get()
        a.findViewById<View>(R.id.welcomeNext).performClick()
        a.onBackPressedDispatcher.onBackPressed()
        assertEquals("Write freely", title(a)); assertFalse(a.isFinishing)
        a.onBackPressedDispatcher.onBackPressed()
        assertTrue(a.isFinishing); assertTrue(seen())
    }

    @Test fun dotsArePillAndCircles() {
        val a = welcome(Lang.EN).get()
        val d = a.resources.displayMetrics.density
        val dots = a.findViewById<LinearLayout>(R.id.welcomeDots)
        assertEquals((24 * d).toInt(), dots.getChildAt(0).layoutParams.width)
        assertEquals((10 * d).toInt(), dots.getChildAt(1).layoutParams.width)
        assertEquals((10 * d).toInt(), dots.getChildAt(0).layoutParams.height)
        a.findViewById<View>(R.id.welcomeNext).performClick()
        assertEquals((10 * d).toInt(), dots.getChildAt(0).layoutParams.width)
        assertEquals((24 * d).toInt(), dots.getChildAt(1).layoutParams.width)
    }

    @Test fun pageSurvivesRecreation() {
        val c = welcome(Lang.EN)
        c.get().findViewById<View>(R.id.welcomeNext).performClick()
        c.get().findViewById<View>(R.id.welcomeNext).performClick()
        c.recreate()
        assertEquals("Images, drawings and voice", title(c.get()))
    }

    @Test fun tileAndIconSizes() {
        val a = welcome(Lang.EN).get(); val d = a.resources.displayMetrics.density
        assertEquals((160 * d).toInt(), a.findViewById<View>(R.id.welcomeIconBg).layoutParams.width)
        assertEquals((84 * d).toInt(), a.findViewById<View>(R.id.welcomeIcon).layoutParams.width)
        assertEquals(34f, a.findViewById<TextView>(R.id.welcomeTitle).textSize / d, 0.5f)
    }

    @Test fun replayFromSettings() {
        TestKit.reset(Lang.EN, welcomeSeen = true)
        val s = Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().get()
        s.findViewById<View>(R.id.rowWelcome).performClick()
        assertEquals(WelcomeActivity::class.java.name, shadowOf(s).nextStartedActivity.component!!.className)
    }
}
