package com.pridefulapps.ads

import com.pridefulapps.ads.core.OwnScreens
import com.pridefulapps.ads.policy.ReturnBlock
import com.pridefulapps.ads.policy.ReturnVisit
import com.pridefulapps.ads.policy.block
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppOpenReturnTest {

    private fun ReturnVisit.block(welcomeBack: Boolean = false) =
        block(minAwayMs = 30_000, hasWelcomeBackScreen = welcomeBack)

    @Test
    fun `a normal return may show an ad`() {
        assertNull(ReturnVisit(awayMs = 30_000).block())
    }

    @Test
    fun `each of these keeps the ad away`() {
        val away = ReturnVisit(awayMs = 60_000)
        val cases = mapOf(
            away.copy(isColdStart = true) to ReturnBlock.COLD_START,
            away.copy(isConsentRunning = true) to ReturnBlock.CONSENT_RUNNING,
            // Home during an interstitial, or while the splash screen still waits for its own ad.
            away.copy(isAnotherAdOpen = true) to ReturnBlock.ANOTHER_AD,
            away.copy(leftThroughApp = true) to ReturnBlock.LEFT_THROUGH_APP,
            away.copy(awayMs = 29_999) to ReturnBlock.SHORT_TRIP,
            away.copy(isNewScreen = true) to ReturnBlock.NEW_SCREEN,
            away.copy(isOwnScreen = false) to ReturnBlock.OTHER_SDK,
            away.copy(isMarked = true) to ReturnBlock.MARKED,
            away.copy(hasVisibleAd = true) to ReturnBlock.AD_ON_SCREEN,
        )
        cases.forEach { (visit, expected) -> assertEquals(expected, visit.block()) }
    }

    @Test
    fun `the Welcome back screen only lifts the rule about banners`() {
        val withBanner = ReturnVisit(awayMs = 60_000, hasVisibleAd = true)
        assertNull(withBanner.block(welcomeBack = true))
        assertEquals(ReturnBlock.MARKED, withBanner.copy(isMarked = true).block(welcomeBack = true))
        assertEquals(ReturnBlock.SHORT_TRIP, withBanner.copy(awayMs = 5_000).block(welcomeBack = true))
    }

    @Test
    fun `screens of other SDKs are told apart from the app's own`() {
        val screens = OwnScreens(listOf("com.shop.app", "com.shop.app.debug", ""))
        listOf("com.shop.app.MainActivity", "com.shop.feature.ListActivity")
            .forEach { assertTrue(it, screens.isOwn(it)) }
        listOf(
            "com.razorpay.CheckoutActivity",
            "com.google.android.libraries.ads.mobile.sdk.common.AdActivity",
            "com.facebook.FacebookActivity",
            "com.shopping.Other",
        ).forEach { assertFalse(it, screens.isOwn(it)) }
    }

    @Test
    fun `a country domain doesn't make every company there the same app`() {
        val screens = OwnScreens(listOf("in.co.shop.app"))
        assertTrue(screens.isOwn("in.co.shop.ui.MainActivity"))
        assertFalse(screens.isOwn("in.co.bank.PayActivity"))
    }
}
