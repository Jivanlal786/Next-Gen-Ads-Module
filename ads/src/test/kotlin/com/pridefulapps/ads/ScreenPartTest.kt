package com.pridefulapps.ads

import com.pridefulapps.ads.core.ScreenPart
import com.pridefulapps.ads.core.anySeen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPartTest {

    private object Marked : NoAds
    private object MarkedForReturn : NoAppOpenAds
    private object Plain

    private class Part(
        override val owner: Any,
        override val isSeen: Boolean = true,
        override val children: List<ScreenPart> = emptyList(),
    ) : ScreenPart

    private fun noAds(vararg parts: ScreenPart) = parts.toList().anySeen { it is NoAds }

    @Test
    fun `a marked fragment counts only while the user sees it`() {
        assertTrue(noAds(Part(Plain, isSeen = false), Part(Marked)))
        assertFalse("hidden tab or page behind", noAds(Part(Plain), Part(Marked, isSeen = false)))
    }

    @Test
    fun `a nested fragment counts, but not inside a hidden parent`() {
        assertTrue(noAds(Part(Plain, children = listOf(Part(Plain, children = listOf(Part(Marked)))))))
        assertFalse(noAds(Part(Plain, isSeen = false, children = listOf(Part(Marked)))))
    }

    @Test
    fun `NoAds also keeps app open ads away, NoAppOpenAds leaves other ads alone`() {
        assertTrue(listOf(Part(Marked)).anySeen { it is NoAppOpenAds })
        assertFalse(noAds(Part(MarkedForReturn)))
    }
}
