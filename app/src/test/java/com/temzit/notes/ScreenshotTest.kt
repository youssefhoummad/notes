package com.temzit.notes

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders real screens to PNGs under build/shots for visual inspection (run with -Pshots). */
abstract class ShotBase(private val tag: String) {
    private val dir = File("build/shots").also { it.mkdirs() }

    private fun snap(a: Activity, name: String) {
        TestKit.settle(600)
        val dm = a.resources.displayMetrics
        val v = a.window.decorView
        v.layoutDirection = a.resources.configuration.layoutDirection
        v.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, dm.widthPixels, dm.heightPixels)
        val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(dir, "$tag-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    protected fun run(lang: String) {
        TestKit.reset(lang, welcomeSeen = true); TestKit.seed()
        val m = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible().get()
        TestKit.settle(); snap(m, "$lang-main")
        m.findViewById<View>(R.id.tabTasks).performClick(); TestKit.settle(); snap(m, "$lang-tasks")
        val s = Robolectric.buildActivity(SettingsActivity::class.java).create().start().resume().visible().get()
        snap(s, "$lang-settings")
        val id = Db.get(TestKit.app).listNotes(null).first().id
        val e = Robolectric.buildActivity(SurfaceEditorActivity::class.java, Intent(TestKit.app, SurfaceEditorActivity::class.java).putExtra("note_id", id)).create().start().resume().visible().get()
        snap(e, "$lang-editor")
        for (i in 0..3) {
            val w = Robolectric.buildActivity(WelcomeActivity::class.java).create().start().resume().visible().get()
            repeat(i) { w.findViewById<View>(R.id.welcomeNext).performClick() }
            val p = w.findViewById<View>(R.id.welcomePage); p.animate().cancel(); p.alpha = 1f; p.translationX = 0f
            snap(w, "$lang-welcome${i + 1}")
        }
    }
}

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ShotPhoneArTest : ShotBase("phone") { @Test fun ar() = run(Lang.AR) }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ShotPhoneEnTest : ShotBase("phone") { @Test fun en() = run(Lang.EN) }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "sw800dp-w800dp-h1280dp-xhdpi")
class ShotTabletPortraitEnTest : ShotBase("tabletP") { @Test fun en() = run(Lang.EN) }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "sw800dp-w800dp-h1280dp-xhdpi")
class ShotTabletPortraitArTest : ShotBase("tabletP") { @Test fun ar() = run(Lang.AR) }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "sw800dp-w1280dp-h800dp-land-xhdpi")
class ShotTabletLandEnTest : ShotBase("tabletL") { @Test fun en() = run(Lang.EN) }

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "sw800dp-w1280dp-h800dp-land-xhdpi")
class ShotTabletLandArTest : ShotBase("tabletL") { @Test fun ar() = run(Lang.AR) }
