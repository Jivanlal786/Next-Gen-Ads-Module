package com.pridefulapps.ads

import com.pridefulapps.ads.inline.RowSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class RowSlotsTest {

    private class Slot(val key: String, val kind: String = "native")

    private val onScreen = mutableSetOf<String>()
    private val destroyed = mutableListOf<String>()
    private var created = 0
    private val slots = RowSlots<Slot>(
        maxRows = 3,
        isOnScreen = { it.key in onScreen },
        destroy = { destroyed += it.key },
    )

    private fun row(key: String, kind: String = "native") =
        slots.row(key, isSame = { it.kind == kind }) { Slot(key, kind).also { created++ } }

    @Test
    fun `each row has its own ad and keeps it when it is bound again`() {
        val first = row("ad_1")
        assertNotSame(first, row("ad_2"))
        repeat(20) { assertSame(first, row("ad_1")) }
        assertEquals(2, created)
    }

    @Test
    fun `past the limit the row used longest ago goes, never one on screen`() {
        onScreen += "ad_1"
        listOf("ad_1", "ad_2", "ad_3", "ad_4").forEach { row(it) }
        assertEquals(listOf("ad_2"), destroyed)
        row("ad_3")
        row("ad_5")
        assertEquals(listOf("ad_2", "ad_4"), destroyed)
    }

    @Test
    fun `rows on screen can go over the limit`() {
        val keys = (1..5).map { "ad_$it" }
        onScreen += keys
        keys.forEach { row(it) }
        assertEquals(emptyList<String>(), destroyed)
        assertEquals(keys, slots.all.map { it.key })
    }

    @Test
    fun `another kind of ad in the same place replaces the old one`() {
        row("ad_1")
        row("ad_1", kind = "banner")
        fun container(kind: String) = slots.container(7, isSame = { it.kind == kind }) { Slot("place", kind) }
        val place = container("banner")
        assertSame(place, container("banner"))
        container("native")
        assertEquals(listOf("ad_1", "place"), destroyed)
        assertEquals(2, slots.all.size)
    }
}
