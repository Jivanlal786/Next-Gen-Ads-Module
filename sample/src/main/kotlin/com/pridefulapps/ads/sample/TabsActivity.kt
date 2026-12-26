package com.pridefulapps.ads.sample

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.pridefulapps.ads.BannerAdManager
import com.pridefulapps.ads.NoAds
import com.pridefulapps.ads.sample.databinding.ActivityTabsBinding

/** One banner for two tabs. It steps aside on the payment tab and comes back without a new request. */
class TabsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityTabsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        if (savedInstanceState == null) {
            val payment = PaymentTabFragment()
            supportFragmentManager.beginTransaction()
                .add(R.id.tab_content, HomeTabFragment(), TAG_HOME)
                .add(R.id.tab_content, payment, TAG_PAYMENT)
                .hide(payment)
                .commit()
        }
        binding.homeTab.setOnClickListener { showTab(TAG_HOME) }
        binding.paymentTab.setOnClickListener { showTab(TAG_PAYMENT) }

        BannerAdManager.show(this, binding.tabsBanner, screen = SCREEN)
    }

    private fun showTab(tag: String) {
        val change = supportFragmentManager.beginTransaction()
        supportFragmentManager.fragments.forEach { if (it.tag == tag) change.show(it) else change.hide(it) }
        change.commit()
    }

    private companion object {
        const val SCREEN = "tabs"
        const val TAG_HOME = "home"
        const val TAG_PAYMENT = "payment"
    }
}

class HomeTabFragment : Fragment(R.layout.fragment_home_tab)

class PaymentTabFragment : Fragment(R.layout.fragment_payment_tab), NoAds
