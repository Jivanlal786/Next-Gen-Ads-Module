package com.pridefulapps.ads.fullscreen

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import com.pridefulapps.ads.core.adsThemedContext
import com.pridefulapps.ads.core.inflater
import com.pridefulapps.ads.databinding.AdsWelcomeBackBinding

/** Hides the page under an app open ad. Banners ask [isCovering] and step aside for that time. */
internal class WelcomeBackScreen {

    private var cover: View? = null
    private var hostId: String? = null

    fun isCovering(id: String): Boolean = hostId == id

    fun show(activity: Activity, id: String) {
        val view = AdsWelcomeBackBinding.inflate(activity.adsThemedContext().inflater()).root
        (activity.window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        cover = view
        hostId = id
    }

    fun hide() {
        (cover?.parent as? ViewGroup)?.removeView(cover)
        cover = null
        hostId = null
    }

    /** After a rotation the ID still counts as covered, but the old view must go. */
    fun onDestroyed(activity: Activity) {
        if (activity.window.decorView === cover?.parent) cover = null
    }
}
