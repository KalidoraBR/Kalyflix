package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.timingbank.SegmentMark
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.data.timingbank.TimingEdge
import com.nuvio.tv.data.timingbank.TimingMarks
import com.nuvio.tv.data.timingbank.TimingSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingPanelControllerTest {
    private class FakeHost : TimingPanelHost {
        var marks = TimingMarks()
        var fixed: Int? = null
        var sent = 0
        val seeks = mutableListOf<Pair<Int, Long>>()
        override val bank get() = TimingBankUiState(marks = marks)
        override var positionSeconds = 51.4
        override var appIntervals: List<SkipInterval> = emptyList()
        override fun mark(segment: TimingSegment, edge: TimingEdge, seconds: Double) {
            marks = marks.with(segment, marks[segment].mark(edge, seconds, fixed))
        }
        override fun adjust(segment: TimingSegment, edge: TimingEdge, delta: Int) {
            marks = marks.with(segment, marks[segment].adjust(edge, delta, fixed))
        }
        override fun setAbsent(segment: TimingSegment, absent: Boolean) {
            marks = marks.with(segment, marks[segment].withAbsent(absent))
        }
        override fun clear() { marks = TimingMarks() }
        override fun copyPrevious() = Unit
        override fun send() { sent++ }
        override fun seek(seconds: Int, delayMs: Long) { seeks += seconds to delayMs }
        override fun onImportedFromApp() = Unit
        override fun close() = Unit
    }

    private val host = FakeHost()
    private val panel = TimingPanelController(host)
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    @Test
    fun `ok marks here and arrows adjust one second`() {
        panel.onKey(ok)
        assertEquals(51, host.marks.opening.start)
        assertTrue(panel.adjusting)
        panel.onKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        panel.onKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        panel.onKey(KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals(52, host.marks.opening.start)
        assertEquals(52 to 350L, host.seeks.last())
        assertTrue(panel.onBack())
        assertFalse(panel.onBack())
    }

    @Test
    fun `start with a fixed length jumps to the computed end`() {
        host.fixed = 90
        panel.onKey(ok)
        assertEquals(TimingEdge.END.ordinal, panel.column)
        assertEquals(141 to 60L, host.seeks.single())
    }

    @Test
    fun `opens on the first missing time`() {
        host.marks = TimingMarks(opening = SegmentMark(start = 1, end = 2), recap = SegmentMark(absent = true))
        panel.reset()
        assertEquals(TimingSegment.ENDING.ordinal, panel.row)
        assertEquals(0, panel.column)
    }

    @Test
    fun `holding ok does not mark twice and send is the first button`() {
        panel.onKey(ok, repeatCount = 1)
        assertTrue(host.marks.isEmpty)
        repeat(5) { panel.onKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(TimingPanelController.ACTIONS_ROW, panel.row)
        panel.onKey(ok)
        assertEquals(1, host.sent)
    }

    @Test
    fun `brings the times the app already knows`() {
        host.appIntervals = listOf(
            SkipInterval(10.0, 100.0, "op", "chapter"),
            SkipInterval(1300.0, Double.MAX_VALUE, "ed", "chapter")
        )
        val index = panel.actions.indexOf(TimingPanelAction.FROM_APP)
        repeat(3) { panel.onKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(index) { panel.onKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        panel.onKey(ok)
        assertEquals(10, host.marks.opening.start)
        assertEquals(100, host.marks.opening.end)
        assertTrue(host.marks[TimingSegment.ENDING].start == null)
    }

    @Test
    fun `bank intervals win and a long scene after the ending holds the next episode`() {
        val bank = listOf(SkipInterval(1300.0, 1390.0, "ed", "timingbank"))
        val others = listOf(SkipInterval(5.0, 95.0, "op", "aniskip"), SkipInterval(1310.0, 1400.0, "outro", "aniskip"))
        val merged = mergeBankIntervals(bank, others)
        assertEquals(listOf("timingbank", "aniskip"), merged.map { it.provider })
        assertEquals(1390.0, withPostEndingScene(merged, bank.single(), 1_450_000L).last().startTime, 0.0)
        assertEquals("post-credits", withPostEndingScene(merged, bank.single(), 1_450_000L).last().type)
        assertEquals(merged, withPostEndingScene(merged, bank.single(), 1_400_000L))
        assertEquals(merged, withPostEndingScene(merged, null, 1_450_000L))
    }
}
