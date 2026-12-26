package com.pridefulapps.ads.sample

import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.AppOpenAdManager
import com.pridefulapps.ads.BannerAdManager
import com.pridefulapps.ads.BannerSize
import com.pridefulapps.ads.DirectFullScreenAdManager
import com.pridefulapps.ads.FullScreenAdManager
import com.pridefulapps.ads.InterstitialAdManager
import com.pridefulapps.ads.NativeAdManager
import com.pridefulapps.ads.RewardedAdManager
import com.pridefulapps.ads.RewardedInterstitialAdManager
import com.pridefulapps.ads.sample.databinding.ActivityTestBinding
import com.pridefulapps.ads.sample.databinding.ViewTestFullScreenBinding
import kotlinx.coroutines.launch

/** Every ad type on one screen, with the result in words. It uses Google's test ads only, see SampleApp. */
class TestActivity : AppCompatActivity() {

    private class TestIds(val adId: String?, val fallbackAdId: String?)

    private lateinit var binding: ActivityTestBinding
    private var hasBanner = false
    private var hasNative = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityTestBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        binding.clearLog.setOnClickListener { AdLog.clear() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AdLog.lines.collect { lines ->
                    binding.log.text = lines.joinToString("\n").ifEmpty { getString(R.string.test_log_empty) }
                }
            }
        }

        binding.showBanner.setOnClickListener { showBanner() }
        binding.showNative.setOnClickListener { showNative() }
        binding.nativeList.setOnClickListener { startActivity(Intent(this, ListActivity::class.java)) }
        // The containers open and close by themselves, so each layout pass can bring a new state.
        binding.adArea.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            binding.adArea.post {
                showState(hasBanner, binding.testBanner, binding.bannerState)
                showState(hasNative, binding.testNative, binding.nativeState)
            }
        }

        bindDirect(binding.interstitial, R.string.test_interstitial, InterstitialAdManager)
        bindDirect(binding.rewarded, R.string.test_rewarded, RewardedAdManager)
        bindRewardedInterstitial(binding.rewardedInterstitial)
        bindDirect(binding.appOpen, R.string.test_app_open, AppOpenAdManager)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(HAS_BANNER, hasBanner)
        outState.putBoolean(HAS_NATIVE, hasNative)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        // The chips have their choice back now, so this is the same call as before and brings the same ad back.
        if (savedInstanceState.getBoolean(HAS_BANNER)) showBanner()
        if (savedInstanceState.getBoolean(HAS_NATIVE)) showNative()
    }

    // region banner and native

    private fun showBanner() {
        hasBanner = true
        val ids = ids()
        val size = BANNER_SIZES[binding.bannerSizes.checkedChipId] ?: BannerSize.ADAPTIVE
        val container = binding.testBanner
        when (binding.bannerMethods.checkedChipId) {
            R.id.method_banner_only ->
                BannerAdManager.showBannerOnly(this, container, size, SCREEN, ids.adId, ids.fallbackAdId)
            R.id.method_native_only ->
                BannerAdManager.showNativeOnly(this, container, size, SCREEN, ids.adId, ids.fallbackAdId)
            // Here the native banner is the fallback.
            else -> BannerAdManager.show(this, container, size, SCREEN, ids.adId, nativeAdId = ids.fallbackAdId)
        }
        showState(hasBanner, container, binding.bannerState)
    }

    private fun showNative() {
        hasNative = true
        val ids = ids()
        NativeAdManager.show(this, binding.testNative, SCREEN, ids.adId, ids.fallbackAdId)
        showState(hasNative, binding.testNative, binding.nativeState)
    }

    private fun showState(isAsked: Boolean, container: FrameLayout, label: TextView) {
        val text = if (isAsked) container.describeAd() else getString(R.string.test_state_none)
        // Setting the same text again would start another layout pass.
        if (label.text.toString() != text) label.text = text
    }

    // endregion

    // region full-screen ads

    private fun bindDirect(row: ViewTestFullScreenBinding, @StringRes title: Int, manager: DirectFullScreenAdManager) {
        bindRow(row, title, manager)
        row.show.setOnClickListener {
            val ids = ids()
            manager.show(this, SCREEN, ids.adId, ids.fallbackAdId) { report(title, it) }
        }
        row.loadAndShow.setOnClickListener {
            val ids = ids()
            manager.loadAndShow(this, SCREEN, ids.adId, ids.fallbackAdId) { report(title, it) }
        }
    }

    private fun bindRewardedInterstitial(row: ViewTestFullScreenBinding) {
        val title = R.string.test_rewarded_interstitial
        val rewardText = getString(R.string.reward_text)
        bindRow(row, title, RewardedInterstitialAdManager)
        row.show.setOnClickListener {
            val ids = ids()
            RewardedInterstitialAdManager.show(this, rewardText, SCREEN, ids.adId, ids.fallbackAdId) {
                report(title, it)
            }
        }
        row.loadAndShow.setOnClickListener {
            val ids = ids()
            RewardedInterstitialAdManager.loadAndShow(this, rewardText, SCREEN, ids.adId, ids.fallbackAdId) {
                report(title, it)
            }
        }
    }

    private fun bindRow(row: ViewTestFullScreenBinding, @StringRes title: Int, manager: FullScreenAdManager) {
        row.title.setText(title)
        row.preload.setOnClickListener {
            val ids = ids()
            manager.preload(SCREEN, ids.adId, ids.fallbackAdId)
            val isReady = manager.isReady(SCREEN, ids.adId, ids.fallbackAdId)
            val state = if (isReady) R.string.test_preload_ready else R.string.test_preload_started
            AdLog.add("${getString(title)}: ${getString(state)}")
        }
    }

    private fun report(@StringRes title: Int, result: AdResult) =
        AdLog.add("${getString(title)}: ${describe(result)}")

    // endregion

    private fun ids(): TestIds = when (binding.idChoices.checkedChipId) {
        R.id.id_fallback -> TestIds(adId = BROKEN_ID, fallbackAdId = getString(R.string.test_fallback_id))
        R.id.id_empty -> TestIds(adId = "", fallbackAdId = getString(R.string.test_fallback_id))
        else -> TestIds(adId = null, fallbackAdId = null)
    }

    private companion object {
        const val SCREEN = "test"
        const val BROKEN_ID = "broken-id"
        const val HAS_BANNER = "has_banner"
        const val HAS_NATIVE = "has_native"
        val BANNER_SIZES = mapOf(
            R.id.size_collapsible to BannerSize.COLLAPSIBLE,
            R.id.size_standard to BannerSize.STANDARD,
            R.id.size_large to BannerSize.LARGE,
            R.id.size_medium to BannerSize.MEDIUM,
            R.id.size_native_65 to BannerSize.NATIVE_BANNER_65,
        )
    }
}
