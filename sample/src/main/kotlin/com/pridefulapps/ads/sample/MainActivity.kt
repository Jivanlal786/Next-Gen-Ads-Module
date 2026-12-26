package com.pridefulapps.ads.sample

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import com.pridefulapps.ads.AdResult
import com.pridefulapps.ads.Ads
import com.pridefulapps.ads.BannerAdManager
import com.pridefulapps.ads.InterstitialAdManager
import com.pridefulapps.ads.RewardedAdManager
import com.pridefulapps.ads.RewardedInterstitialAdManager
import com.pridefulapps.ads.openLink
import com.pridefulapps.ads.sample.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        // IDs for this Activity. In a real app they come from your Remote Config.
        BannerAdManager.show(
            this,
            binding.bannerContainer,
            screen = "main",
            adId = getString(R.string.main_banner_id),
            nativeAdId = getString(R.string.main_native_banner_id),
        )

        binding.testAll.setOnClickListener { startActivity(Intent(this, TestActivity::class.java)) }
        binding.interstitialPreloaded.setOnClickListener {
            InterstitialAdManager.show(this) { openDetail(it) }
        }
        binding.interstitialLoad.setOnClickListener {
            // IDs for this click. The second one is tried when the first one fails to load.
            InterstitialAdManager.loadAndShow(
                this,
                adId = getString(R.string.click_interstitial_id),
                fallbackAdId = getString(R.string.click_interstitial_fallback_id),
            ) { openDetail(it) }
        }
        binding.rewarded.setOnClickListener {
            RewardedAdManager.loadAndShow(this) { giveReward(it) }
        }
        binding.rewardedInterstitial.setOnClickListener {
            RewardedInterstitialAdManager.loadAndShow(this, getString(R.string.reward_text)) { giveReward(it) }
        }
        binding.banners.setOnClickListener { startActivity(Intent(this, BannerActivity::class.java)) }
        binding.tabs.setOnClickListener { startActivity(Intent(this, TabsActivity::class.java)) }
        binding.listAds.setOnClickListener { startActivity(Intent(this, ListActivity::class.java)) }
        binding.link.setOnClickListener { Ads.openLink(this, getString(R.string.link_url)) }
        binding.premium.setOnClickListener { Ads.setPremium(!Ads.isPremium) }
        binding.theme.setOnClickListener { switchTheme() }
        binding.privacy.setOnClickListener { Ads.showPrivacyOptions(this) }
    }

    override fun onResume() {
        super.onResume()
        binding.privacy.isVisible = Ads.isPrivacyOptionsRequired
    }

    private fun openDetail(result: AdResult) {
        showResult(result)
        startActivity(Intent(this, DetailActivity::class.java))
    }

    private fun giveReward(result: AdResult) {
        // Premium users have no ads, so they get the reward anyway.
        val getsReward = result is AdResult.Rewarded || Ads.isPremium
        if (getsReward) showToast(getString(R.string.reward_given)) else showResult(result)
    }

    private fun showResult(result: AdResult) = showToast(result.toString())

    private fun showToast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun switchTheme() {
        val nightMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val isNight = nightMode == Configuration.UI_MODE_NIGHT_YES
        AppCompatDelegate.setDefaultNightMode(
            if (isNight) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES,
        )
    }
}
