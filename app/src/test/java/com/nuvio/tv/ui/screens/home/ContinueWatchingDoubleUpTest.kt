package com.nuvio.tv.ui.screens.home

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueWatchingDoubleUpTest {
    private val card = mockk<ContinueWatchingItem>() to 2
    private val keys = ContinueWatchingDoubleUp(windowMs = 450L)
    private fun up(at: Long, focused: Pair<ContinueWatchingItem, Int>? = card, repeated: Boolean = false) =
        keys.onKeyDown(isUp = true, repeated = repeated, atMs = at, focused = focused)

    @Test
    fun `second quick press opens the card that had focus even if focus moved`() {
        assertNull(up(1_000L))
        assertEquals(card, up(1_300L, focused = null))
        assertNull(up(1_400L, focused = null))
    }

    @Test
    fun `slow presses holding and other keys do not open`() {
        assertNull(up(1_000L))
        assertNull(up(1_600L))
        assertNull(up(1_650L, repeated = true))
        assertNull(up(1_700L))
        assertNull(keys.onKeyDown(isUp = false, repeated = false, atMs = 1_750L, focused = card))
        assertNull(up(1_800L))
    }

    @Test
    fun `presses outside continue watching do not open`() {
        assertNull(up(1_000L, focused = null))
        assertNull(up(1_200L, focused = null))
    }
}
