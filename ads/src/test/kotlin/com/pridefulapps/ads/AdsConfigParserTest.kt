package com.pridefulapps.ads

import com.pridefulapps.ads.config.AdLimits
import com.pridefulapps.ads.config.AdsConfigParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdsConfigParserTest {

    private val warnings = mutableListOf<String>()
    private val parser = AdsConfigParser(testConfig(), useTestIds = false) { warnings += it }

    private fun idFrom(value: Any?) = parser.parse(mapOf("ids" to mapOf("banner" to value))).idFor(AdFormat.BANNER)

    @Test
    fun `no config gives the built-in values`() {
        assertEquals(testConfig(), parser.parse(emptyMap()))
    }

    @Test
    fun `missing id uses the built-in one`() {
        assertEquals(AD_ID, parser.parse(mapOf("ids" to mapOf("native" to ""))).idFor(AdFormat.BANNER))
        assertEquals(AD_ID, idFrom(null))
    }

    @Test
    fun `empty id turns the format off`() {
        assertEquals("", idFrom(""))
        assertEquals("", idFrom("  "))
    }

    @Test
    fun `broken id uses the built-in one and warns`() {
        assertEquals(AD_ID, idFrom("ca-app-pub-123/456"))
        assertEquals(AD_ID, idFrom(12))
        assertEquals(2, warnings.size)
    }

    @Test
    fun `placeholder id of zeros uses the built-in one and warns`() {
        assertEquals(AD_ID, idFrom("ca-app-pub-0000000000000000/0000000000"))
        assertEquals(AD_ID, idFrom("ca-app-pub-0000000000000000/1234567890"))
        assertEquals(AD_ID, idFrom("ca-app-pub-1234567890123456/0000000000"))
        assertEquals(3, warnings.size)
    }

    @Test
    fun `valid id is used without extra spaces`() {
        assertEquals(OTHER_AD_ID, idFrom(" $OTHER_AD_ID "))
    }

    @Test
    fun `test ids replace real ones but an empty id stays off`() {
        val config = AdsConfigParser(testConfig(), useTestIds = true) {}.parse(mapOf("ids" to mapOf("native" to "")))
        assertTrue(config.idFor(AdFormat.BANNER).startsWith("ca-app-pub-3940256099942544/"))
        assertEquals("", config.idFor(AdFormat.NATIVE))
    }

    @Test
    fun `status accepts the usual spellings and ignores nonsense`() {
        listOf(false, "false", "OFF", 0).forEach { assertFalse("$it", parser.parse(mapOf("status" to it)).enabled) }
        listOf(true, "True", "on", 1, "flase", null).forEach {
            assertTrue("$it", parser.parse(mapOf("status" to it)).enabled)
        }
    }

    @Test
    fun `reload after a click is off until Remote Config or the app turns it on`() {
        fun reload(value: Any?) = parser.parse(mapOf("native_reload_on_click" to value)).nativeReloadOnClick
        assertFalse(parser.parse(emptyMap()).nativeReloadOnClick)
        assertTrue(reload(true))
        assertTrue(reload("true"))
        assertFalse(reload("yes please"))

        val onInApp = AdsConfigParser(testConfig().copy(nativeReloadOnClick = true), useTestIds = false) {}
        assertTrue(onInApp.parse(emptyMap()).nativeReloadOnClick)
        assertFalse(onInApp.parse(mapOf("native_reload_on_click" to false)).nativeReloadOnClick)
    }

    @Test
    fun `limits stay in range, and 0 switches an interstitial condition off`() {
        val limits = parser.parse(
            mapOf(
                "interstitial_every_actions" to 0,
                "interstitial_gap_seconds" to -5,
                "interstitial_session_limit" to 100_000,
                "load_timeout_seconds" to 600,
                "app_open_min_away_seconds" to 45,
            ),
        ).limits
        assertEquals(
            AdLimits(
                interstitialEveryActions = 0,
                interstitialGapSeconds = 0,
                interstitialSessionLimit = 50,
                loadTimeoutSeconds = 15,
                appOpenMinAwaySeconds = 45,
            ),
            limits,
        )
    }

    @Test
    fun `numbers of any type are read`() {
        fun gap(value: Any) = parser.parse(mapOf("interstitial_gap_seconds" to value)).limits.interstitialGapSeconds
        assertEquals(90, gap(90))
        assertEquals(90, gap(90L))
        assertEquals(90, gap(90.7))
        assertEquals(90, gap("90"))
        assertEquals(60, gap("ninety"))
        assertEquals(3_600, gap(Long.MAX_VALUE))
    }

    // region IDs per screen

    private fun screens(vararg home: Pair<String, Any?>) = mapOf("home" to mapOf(*home))

    @Test
    fun `a screen uses its own id, other screens and formats the common one`() {
        val config = parser.parse(mapOf("screens" to screens("banner" to OTHER_AD_ID)))
        assertEquals(OTHER_AD_ID, config.idFor(AdFormat.BANNER, "home"))
        assertEquals(AD_ID, config.idFor(AdFormat.NATIVE_BANNER, "home"))
        assertEquals(AD_ID, config.idFor(AdFormat.BANNER, "settings"))
        assertEquals(AD_ID, config.idFor(AdFormat.BANNER))
    }

    @Test
    fun `an empty screen id turns the ad off on that screen only`() {
        val config = parser.parse(mapOf("screens" to screens("interstitial" to "")))
        assertEquals("", config.idFor(AdFormat.INTERSTITIAL, "home"))
        assertEquals(AD_ID, config.idFor(AdFormat.INTERSTITIAL, "settings"))
    }

    @Test
    fun `a broken or placeholder screen id falls back and warns`() {
        val config = parser.parse(
            mapOf("screens" to screens("banner" to "abc", "native" to "ca-app-pub-0000000000000000/0000000000")),
        )
        assertEquals(AD_ID, config.idFor(AdFormat.BANNER, "home"))
        assertEquals(AD_ID, config.idFor(AdFormat.NATIVE, "home"))
        assertEquals(2, warnings.size)
    }

    @Test
    fun `remote ids win over built-in screen ids`() {
        val builtIn = testConfig(screenIds = mapOf("home" to mapOf(AdFormat.BANNER to OTHER_AD_ID)))
        val withScreens = AdsConfigParser(builtIn, useTestIds = false) {}
        fun homeBanner(values: Map<String, Any?>) = withScreens.parse(values).idFor(AdFormat.BANNER, "home")

        assertEquals(OTHER_AD_ID, homeBanner(emptyMap()))
        assertEquals(AD_ID, homeBanner(mapOf("screens" to screens("banner" to AD_ID))))
        assertEquals("the format is off everywhere", "", homeBanner(mapOf("ids" to mapOf("banner" to ""))))
    }

    @Test
    fun `test ids also replace screen ids`() {
        val config = AdsConfigParser(testConfig(), useTestIds = true) {}
            .parse(mapOf("screens" to screens("banner" to OTHER_AD_ID, "native" to "")))
        assertTrue(config.idFor(AdFormat.BANNER, "home").startsWith("ca-app-pub-3940256099942544/"))
        assertEquals("", config.idFor(AdFormat.NATIVE, "home"))
    }

    // endregion

    @Test
    fun `wrong shapes don't crash`() {
        val config = parser.parse(mapOf("ids" to "text", "screens" to mapOf("home" to 5), "status" to mapOf("a" to 1)))
        assertEquals(testConfig(), config)
    }

    @Test
    fun `splash ad type is IS or AOS, and app open for anything else`() {
        fun formatFor(value: Any?) = parser.parse(mapOf("splash_ad_type" to value)).splashAdFormat
        listOf("IS", " is ").forEach { assertEquals(AdFormat.INTERSTITIAL, formatFor(it)) }
        listOf("AOS", "aos", "", null).forEach { assertEquals(AdFormat.APP_OPEN, formatFor(it)) }
        assertTrue(warnings.isEmpty())
        listOf("banner", 7, true).forEach { assertEquals(AdFormat.APP_OPEN, formatFor(it)) }
        assertEquals(3, warnings.size)
    }
}
