package com.pridefulapps.ads.core

import android.app.Activity
import android.graphics.Rect
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import com.pridefulapps.ads.NoAds
import com.pridefulapps.ads.NoAppOpenAds

/** A Fragment and the ones inside it, without Android types so the rules can be tested. */
internal interface ScreenPart {
    val owner: Any
    val isSeen: Boolean
    val children: List<ScreenPart>
}

/** Whether the user sees a part that [matches]. What sits inside an unseen part is unseen too. */
internal fun List<ScreenPart>.anySeen(matches: (Any) -> Boolean): Boolean =
    any { it.isSeen && (matches(it.owner) || it.children.anySeen(matches)) }

private class FragmentPart(private val fragment: Fragment) : ScreenPart {
    override val owner: Any get() = fragment

    /** hide() keeps a Fragment resumed, and a pager keeps its other pages below resumed, so both are checked. */
    override val isSeen: Boolean
        get() = fragment.isResumed && !fragment.isHidden && (fragment.view?.isInFront() ?: true)

    override val children: List<ScreenPart>
        get() = if (fragment.isAdded) fragment.childFragmentManager.fragments.map(::FragmentPart) else emptyList()

    private fun View.isInFront(): Boolean = isShown && (!isLaidOut || getGlobalVisibleRect(Rect()))
}

private fun Activity.shows(matches: (Any) -> Boolean): Boolean =
    matches(this) || (this as? FragmentActivity)?.supportFragmentManager?.fragments.orEmpty()
        .map(::FragmentPart).anySeen(matches)

internal fun Activity.showsNoAds(): Boolean = shows { it is NoAds }

internal fun Activity.showsNoAppOpenAds(): Boolean = shows { it is NoAppOpenAds }

/** For an ad that belongs to this Fragment. Its neighbours don't matter, the ones around it do. */
internal fun Fragment.isNoAds(): Boolean =
    activity is NoAds || generateSequence(this) { it.parentFragment }.any { it is NoAds }
