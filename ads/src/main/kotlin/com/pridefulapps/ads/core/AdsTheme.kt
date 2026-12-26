package com.pridefulapps.ads.core

import android.content.Context
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import com.pridefulapps.ads.R

/**
 * The ad layouts need Material 3 theme colours. An app theme that has them is used as it is,
 * so ads match the app. Any other theme gets the module's own, instead of an inflate crash.
 */
internal fun Context.adsThemedContext(): Context {
    val hasMaterial3 = theme.resolveAttribute(
        com.google.android.material.R.attr.colorSurfaceContainerLow,
        TypedValue(),
        true,
    )
    return if (hasMaterial3) this else ContextThemeWrapper(this, R.style.Theme_PridefulAds)
}

internal fun Context.inflater(): LayoutInflater = LayoutInflater.from(this)
