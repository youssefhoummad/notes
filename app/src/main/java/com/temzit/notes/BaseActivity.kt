package com.temzit.notes

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

/** Every screen: in-app language on the base context, phone/tablet orientation
 *  rule, and a hook for size changes (tablet rotation is handled in place, so an
 *  open note is never recreated and its unsaved state is kept). */
open class BaseActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Responsive.applyOrientation(this)
        super.onCreate(savedInstanceState)
    }

    /** Max width (dp) of the centred content column; 0 = full width. */
    protected open val contentMaxDp: Int = 0

    override fun onContentChanged() {
        super.onContentChanged()
        if (contentMaxDp > 0) Responsive.constrain(this, contentMaxDp)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (contentMaxDp > 0) Responsive.constrain(this, contentMaxDp)
        onSizeChanged()
    }

    protected open fun onSizeChanged() {}
}
