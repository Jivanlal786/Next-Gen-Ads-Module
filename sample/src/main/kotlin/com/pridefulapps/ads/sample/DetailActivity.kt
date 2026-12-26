package com.pridefulapps.ads.sample

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.pridefulapps.ads.NativeAdManager
import com.pridefulapps.ads.sample.databinding.ActivityDetailBinding
import com.pridefulapps.ads.sample.databinding.FragmentDetailBinding

class DetailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
    }
}

/** In a Fragment, with IDs of its own. */
class DetailFragment : Fragment(R.layout.fragment_detail) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val binding = FragmentDetailBinding.bind(view)
        NativeAdManager.show(
            this,
            binding.nativeContainer,
            adId = getString(R.string.detail_native_id),
            fallbackAdId = getString(R.string.detail_native_fallback_id),
        )
    }
}
