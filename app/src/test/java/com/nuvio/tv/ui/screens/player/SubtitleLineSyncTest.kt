package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleLineSyncTest {
    private fun cue(start: Long, end: Long) = SubtitleSyncCue(start, end, "x")

    @Test
    fun `the chosen line lands on the moment of the click`() {
        // Fala aos 60 s na legenda, ouvida aos 75 s: +15 s menos o tempo de apertar.
        assertEquals(14_400L, lineSyncDelayMs(75_000, cue(60_000, 63_000)))
        assertEquals(-10_600L, lineSyncDelayMs(50_000, cue(60_000, 63_000)))
        assertEquals(-200L, lineSyncDelayMs(60_000, cue(60_000, 60_400)))
        assertEquals(0L, lineSyncDelayMs(60_000, cue(60_000, 60_000)))
    }

    @Test
    fun `the list opens on the line being spoken`() {
        val cues = listOf(cue(1_000, 2_000), cue(5_000, 6_000), cue(9_000, 10_000))
        assertEquals(1, currentCueIndex(cues, 5_500))
        assertEquals(1, currentCueIndex(cues, 8_900))
        assertEquals(0, currentCueIndex(cues, 0))
        assertEquals(2, currentCueIndex(cues, 99_000))
    }
}
