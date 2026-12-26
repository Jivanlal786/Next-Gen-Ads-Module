package com.pridefulapps.ads.fullscreen

import android.app.Activity
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.pridefulapps.ads.R
import com.pridefulapps.ads.core.adsThemedContext
import com.pridefulapps.ads.core.inflater
import com.pridefulapps.ads.databinding.AdsDialogIntroBinding
import com.pridefulapps.ads.databinding.AdsDialogLoadingBinding

internal class ActivityAdDialogs : AdDialogs<Activity> {

    private var dialog: AlertDialog? = null
    private var owner: Activity? = null
    private var intro: AdsDialogIntroBinding? = null

    override fun showLoading(screen: Activity, onCancel: (() -> Unit)?) {
        if (owner === screen && intro == null) return
        val binding = AdsDialogLoadingBinding.inflate(screen.adsThemedContext().inflater())
        binding.adsLoadingCancel.isVisible = onCancel != null
        binding.adsLoadingCancel.setOnClickListener { onCancel?.invoke() }
        show(screen, binding.root)
    }

    override fun showIntro(screen: Activity, rewardText: String, secondsLeft: Int, onSkip: () -> Unit) {
        val binding = intro.takeIf { owner === screen } ?: createIntro(screen, rewardText, onSkip)
        binding?.adsIntroCountdown?.text =
            screen.resources.getQuantityString(R.plurals.ads_intro_countdown, secondsLeft, secondsLeft)
    }

    private fun createIntro(screen: Activity, rewardText: String, onSkip: () -> Unit): AdsDialogIntroBinding? {
        val binding = AdsDialogIntroBinding.inflate(screen.adsThemedContext().inflater())
        binding.adsIntroReward.text = rewardText
        binding.adsIntroSkip.setOnClickListener { onSkip() }
        if (!show(screen, binding.root)) return null
        intro = binding
        return binding
    }

    private fun show(screen: Activity, content: View): Boolean {
        hide()
        if (screen.isFinishing || screen.isDestroyed) return false
        dialog = MaterialAlertDialogBuilder(screen.adsThemedContext())
            .setView(content)
            .setCancelable(false)
            .show()
        owner = screen
        return true
    }

    override fun hide() {
        dialog?.dismiss()
        dialog = null
        owner = null
        intro = null
    }

    /** A dialog must close before its Activity goes away, or its window leaks. */
    fun onDestroyed(screen: Activity) {
        if (owner === screen) hide()
    }
}
