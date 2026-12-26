package com.pridefulapps.ads.sample

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.pridefulapps.ads.BannerAdManager
import com.pridefulapps.ads.BannerSize
import com.pridefulapps.ads.sample.databinding.ActivityBannerBinding

/** For testing only. A real screen should hold one banner, not six. */
class BannerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityBannerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        BannerAdManager.showNativeOnly(this, binding.nativeStandard, BannerSize.STANDARD)
        BannerAdManager.showNativeOnly(this, binding.native65, BannerSize.NATIVE_BANNER_65)
        BannerAdManager.showNativeOnly(this, binding.nativeLarge, BannerSize.LARGE)
        BannerAdManager.showNativeOnly(this, binding.nativeMedium, BannerSize.MEDIUM)
        BannerAdManager.showBannerOnly(
            this,
            binding.medium,
            BannerSize.MEDIUM,
            adId = getString(R.string.banner_only_id),
            fallbackAdId = getString(R.string.banner_only_fallback_id),
        )
        BannerAdManager.show(this, binding.collapsible, BannerSize.COLLAPSIBLE)
    }
}
