package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdSpot
import com.pridefulapps.ads.config.AdsConfig
import com.pridefulapps.ads.config.AdsConfigParser
import com.pridefulapps.ads.inline.InlineAdRequest
import com.pridefulapps.ads.inline.InlineKind
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.Readiness
import com.pridefulapps.ads.policy.SavedAdsState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassedAdIdTest {

    private val remoteId = "ca-app-pub-1234567890123456/7777777777"

    private fun config(
        builtIn: AdsConfig = testConfig(),
        useTestIds: Boolean = false,
        vararg remote: Pair<String, Any?>,
    ) = AdsConfigParser(builtIn, useTestIds) {}.parse(mapOf(*remote))

    private fun AdsConfig.banner(adId: String? = PASSED_AD_ID, fallback: String? = null) =
        idsToTry(AdFormat.BANNER, AdSpot("home", adId, fallback))

    private fun ids(value: String) = "ids" to mapOf("banner" to value)
    private fun screens(value: String) = "screens" to mapOf("home" to mapOf("banner" to value))

    @Test
    fun `without a passed id everything stays as it was`() {
        assertEquals(listOf(AD_ID), config().banner(null))
        assertEquals(listOf(remoteId), config(remote = arrayOf(ids(remoteId))).banner(null))
        assertEquals(listOf(OTHER_AD_ID), config(remote = arrayOf(ids(remoteId), screens(OTHER_AD_ID))).banner(null))
        assertNull(config(remote = arrayOf(ids(""))).banner(null, FALLBACK_AD_ID))
    }

    @Test
    fun `a passed id decides alone, whatever the setup and Remote Config say`() {
        val setups = listOf(
            config(),
            config(testConfig(ids = emptyMap())),
            config(testConfig(screenIds = mapOf("home" to mapOf(AdFormat.BANNER to "")))),
            config(remote = arrayOf(ids(remoteId))),
            config(remote = arrayOf(screens(remoteId))),
            config(remote = arrayOf(ids(""))),
            config(remote = arrayOf(screens(""))),
        )
        setups.forEach { assertEquals(listOf(PASSED_AD_ID), it.banner(" $PASSED_AD_ID ")) }
    }

    @Test
    fun `a passed empty id is off, and the fallback is not tried`() {
        assertNull(config().banner("", FALLBACK_AD_ID))
        assertNull(config().banner("  ", FALLBACK_AD_ID))
    }

    @Test
    fun `the fallback comes second, unless it is empty, broken or the same id`() {
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), config().banner(fallback = FALLBACK_AD_ID))
        listOf(null, "", " ", "my-banner", PASSED_AD_ID, " $PASSED_AD_ID").forEach {
            assertEquals(listOf(PASSED_AD_ID), config().banner(fallback = it))
        }
        assertEquals(listOf(AD_ID, FALLBACK_AD_ID), config().banner(null, FALLBACK_AD_ID))
    }

    @Test
    fun `a broken id counts as failed and never turns into the common one`() {
        assertEquals(listOf(FALLBACK_AD_ID), config().banner("my-banner", FALLBACK_AD_ID))
        assertEquals(emptyList<String>(), config().banner("my-banner"))
        assertEquals(emptyList<String>(), config().banner("ca-app-pub-0000000000000000/0000000000", ""))
    }

    @Test
    fun `debug builds use the test id of that ad type for both, and keep off as off`() {
        val test = "ca-app-pub-3940256099942544/9214589741"
        val config = config(testConfig(ids = emptyMap()), useTestIds = true)
        assertEquals(listOf(test), config.banner())
        assertEquals(listOf(test, test), config.banner(fallback = FALLBACK_AD_ID))
        assertNull(config.banner("", FALLBACK_AD_ID))
    }

    private fun guard(config: AdsConfig, readiness: Readiness = Readiness.READY): Pair<AdGuard, AdsState> {
        val time = FakeTime()
        val state = AdsState(FakeStore(), time).apply { restore(SavedAdsState(launches = 5)) }
        time.advance(AdGuard.LAUNCH_GRACE_MS)
        return AdGuard({ config }, state, { readiness }, time) to state
    }

    @Test
    fun `a passed id gets past an empty setup, but not past status, consent, premium or the interstitial rules`() {
        val noIds = testConfig(ids = emptyMap())
        val spot = AdSpot(adId = PASSED_AD_ID, fallbackAdId = FALLBACK_AD_ID)
        fun AdGuard.load() = loadBlock(AdFormat.INTERSTITIAL, spot)

        val (guard, state) = guard(noIds)
        assertEquals(NotShownReason.EMPTY_ID, guard.loadBlock(AdFormat.INTERSTITIAL))
        assertNull(guard.load())
        assertEquals(listOf(PASSED_AD_ID, FALLBACK_AD_ID), guard.idsToLoad(AdFormat.INTERSTITIAL, spot))
        assertEquals(NotShownReason.NOT_ENOUGH_ACTIONS, guard.showBlock(AdFormat.INTERSTITIAL, spot))
        repeat(noIds.limits.interstitialSessionLimit) { state.recordShown(AdFormat.INTERSTITIAL) }
        assertEquals(NotShownReason.SESSION_LIMIT, guard.load())
        assertEquals(emptyList<String>(), guard.idsToLoad(AdFormat.INTERSTITIAL, spot))
        state.setPremium(true)
        assertEquals(NotShownReason.PREMIUM, guard.load())
        assertEquals(NotShownReason.ADS_OFF, guard(noIds.copy(enabled = false)).first.load())
        assertEquals(NotShownReason.NO_CONSENT, guard(noIds, Readiness.NO_CONSENT).first.load())
    }

    private fun tries(kind: InlineKind, spot: AdSpot, native: AdSpot = spot, size: BannerSize = BannerSize.ADAPTIVE) =
        InlineAdRequest(kind, size, spot, native)
            .adsToTry(guard(testConfig()).first, collapsibleUsed = false)
            .map { it.format to it.adUnitId }

    private val both = AdSpot("home", PASSED_AD_ID, FALLBACK_AD_ID)

    @Test
    fun `show tries the banner, then the native banner with its own id`() {
        fun show(adId: String?, nativeAdId: String?) =
            tries(InlineKind.BANNER, AdSpot(adId = adId), AdSpot(adId = nativeAdId))

        val banner = AdFormat.BANNER to PASSED_AD_ID
        assertEquals(listOf(banner, AdFormat.NATIVE_BANNER to OTHER_AD_ID), show(PASSED_AD_ID, OTHER_AD_ID))
        assertEquals(listOf(banner, AdFormat.NATIVE_BANNER to AD_ID), show(PASSED_AD_ID, null))
        assertEquals(listOf(banner), show(PASSED_AD_ID, ""))
        assertEquals(listOf(AdFormat.NATIVE_BANNER to OTHER_AD_ID), show("my-banner", OTHER_AD_ID))
        assertTrue(show("", OTHER_AD_ID).isEmpty())
    }

    @Test
    fun `showBannerOnly never asks for a native banner`() {
        val expected = listOf(AdFormat.BANNER to PASSED_AD_ID, AdFormat.BANNER to FALLBACK_AD_ID)
        assertEquals(expected, tries(InlineKind.BANNER_ONLY, both))
        assertEquals(listOf(AdFormat.BANNER to AD_ID), tries(InlineKind.BANNER_ONLY, AdSpot()))
        assertTrue(tries(InlineKind.BANNER_ONLY, both.copy(adId = "")).isEmpty())
        assertEquals(
            listOf(AdFormat.COLLAPSIBLE_BANNER to PASSED_AD_ID, AdFormat.COLLAPSIBLE_BANNER to FALLBACK_AD_ID),
            tries(InlineKind.BANNER_ONLY, both, size = BannerSize.COLLAPSIBLE),
        )
    }

    @Test
    fun `showBannerOnly has nothing to show in the 65 dp size`() {
        val request = InlineAdRequest(InlineKind.BANNER_ONLY, BannerSize.NATIVE_BANNER_65, both)
        assertTrue(request.isImpossible)
        assertTrue(tries(InlineKind.BANNER_ONLY, both, size = BannerSize.NATIVE_BANNER_65).isEmpty())
        assertFalse(request.copy(kind = InlineKind.NATIVE_BANNER).isImpossible)
        assertFalse(request.copy(kind = InlineKind.BANNER).isImpossible)
    }

    @Test
    fun `showNativeOnly and the native ad never ask for a Google banner`() {
        val kinds = mapOf(InlineKind.NATIVE_BANNER to AdFormat.NATIVE_BANNER, InlineKind.NATIVE to AdFormat.NATIVE)
        kinds.forEach { (kind, format) ->
            BannerSize.entries.forEach { size ->
                assertEquals(listOf(format to PASSED_AD_ID, format to FALLBACK_AD_ID), tries(kind, both, size = size))
            }
            assertTrue(tries(kind, both.copy(adId = "")).isEmpty())
        }
    }

    @Test
    fun `the same call after a rotation is the same place, another id or method is a new one`() {
        fun request(spot: AdSpot, kind: InlineKind = InlineKind.NATIVE_BANNER) = InlineAdRequest(kind, spot = spot)
        assertEquals(request(both), request(both.copy()))
        assertNotEquals(request(both), request(both.copy(adId = OTHER_AD_ID)))
        assertNotEquals(request(both), request(both.copy(fallbackAdId = null)))
        assertNotEquals(request(both), request(both, InlineKind.BANNER_ONLY))
    }
}
