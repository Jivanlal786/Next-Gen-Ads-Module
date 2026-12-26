package com.pridefulapps.ads

import com.pridefulapps.ads.inline.InlineAdRequest
import com.pridefulapps.ads.inline.InlineKind
import com.pridefulapps.ads.nativead.NativeLayout
import com.pridefulapps.ads.policy.AdGuard
import com.pridefulapps.ads.policy.AdsState
import com.pridefulapps.ads.policy.Readiness
import org.junit.Assert.assertEquals
import org.junit.Test

class InlineAdRequestTest {

    private val time = FakeTime()
    private val state = AdsState(FakeStore(), time).apply { restore(FakeStore().load()) }

    private fun formats(
        request: InlineAdRequest,
        collapsibleUsed: Boolean = false,
        vararg off: AdFormat,
    ): List<AdFormat> {
        val config = testConfig(ids = AdFormat.entries.associateWith { if (it in off) "" else AD_ID })
        return request.formatsToTry(AdGuard({ config }, state, { Readiness.READY }, time), collapsibleUsed)
    }

    private val adaptive = InlineAdRequest(InlineKind.BANNER)
    private val collapsible = InlineAdRequest(InlineKind.BANNER, BannerSize.COLLAPSIBLE)

    @Test
    fun `banner falls back to native banner`() {
        assertEquals(listOf(AdFormat.BANNER, AdFormat.NATIVE_BANNER), formats(adaptive))
    }

    @Test
    fun `empty banner id goes straight to the native banner`() {
        assertEquals(listOf(AdFormat.NATIVE_BANNER), formats(adaptive, off = arrayOf(AdFormat.BANNER)))
        assertEquals(emptyList<AdFormat>(), formats(adaptive, off = arrayOf(AdFormat.BANNER, AdFormat.NATIVE_BANNER)))
    }

    @Test
    fun `collapsible once per session, then adaptive`() {
        assertEquals(AdFormat.COLLAPSIBLE_BANNER, formats(collapsible).first())
        assertEquals(AdFormat.BANNER, formats(collapsible, collapsibleUsed = true).first())
        assertEquals(AdFormat.BANNER, formats(collapsible, off = arrayOf(AdFormat.COLLAPSIBLE_BANNER)).first())
    }

    @Test
    fun `the 65 dp size never asks for a Google banner, however it is called`() {
        listOf(InlineKind.BANNER, InlineKind.NATIVE_BANNER).forEach { kind ->
            val request = InlineAdRequest(kind, BannerSize.NATIVE_BANNER_65)
            assertEquals(listOf(AdFormat.NATIVE_BANNER), formats(request))
            assertEquals(emptyList<AdFormat>(), formats(request, off = arrayOf(AdFormat.NATIVE_BANNER)))
        }
    }

    @Test
    fun `the 65 dp size has a layout of its own, its neighbours keep theirs`() {
        assertEquals(NativeLayout.BANNER_65, NativeLayout.forHeight(65))
        assertEquals(NativeLayout.SMALL, NativeLayout.forHeight(64))
        assertEquals(NativeLayout.SMALL, NativeLayout.forHeight(66))
    }

    @Test
    fun `video needs a layout with room for 120 dp`() {
        assertEquals(NativeLayout.SMALL, NativeLayout.forHeight(50))
        assertEquals(NativeLayout.MEDIUM, NativeLayout.forHeight(100))
        assertEquals(NativeLayout.LARGE, NativeLayout.forHeight(250))
    }
}
