package com.nuvio.tv.data.timingbank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** As mesmas regras do teste do Legacy (tests/minutagem_guarda.c), sem rede nem disco de verdade. */
class TimingBankQueueTest {
    private class Disk : TimingBankStorage {
        var saved: List<SavedTiming> = emptyList()
        var sent: List<SentTiming> = emptyList()
        override fun saveMarks(items: List<SavedTiming>) { saved = items }
        override fun saveSent(items: List<SentTiming>) { sent = items }
    }

    private val disk = Disk()
    private val bank = TimingBankProtocol.parseTimings(
        """{"success":true,"series":[{"tmdbId":"239741","imdbId":"tt0188340"}],
           "fixedTimings":[{"tmdbId":"239741","opening":"01:13","recap":"","ending":"01:01"}]}"""
    )!!

    private fun queue(startedAt: Long = 0L) = TimingBankQueue(disk, disk.saved, disk.sent, startedAt)
    private fun episode(number: Int) = TimingEpisode(EpisodeKey("tt0188340", 1, number), "Kamen Rider Kuuga")

    @Test
    fun `marks survive changing the episode without sending`() {
        val queue = queue().also { it.updateBank(bank, 0) }
        queue.open(episode(1), 0)
        assertEquals(73, queue.fixedSeconds(TimingSegment.OPENING))
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 10)
        queue.open(episode(2), 20)
        assertTrue(queue.marks.isEmpty)
        queue.open(episode(1), 30)
        assertEquals(51, queue.marks.opening.start)
        assertEquals(124, queue.marks.opening.end)
        assertTrue(queue.marks.opening.isComputed(TimingEdge.END))
        assertEquals(TimingState.NEW, queue.state)
        queue.open(episode(1), 40)
        assertEquals(51, queue.marks.opening.start)
    }

    @Test
    fun `failed send stays queued and is retried after one minute`() {
        val queue = queue()
        queue.open(episode(1), 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 0)
        assertEquals(SendRequest.QUEUED, queue.requestSend(1450.0, 0))
        assertEquals(episode(1).key, queue.beginNext(0)?.key)
        assertEquals(SendOutcome.FAILED, queue.finish(success = false, now = 100))
        assertEquals(TimingState.QUEUED, queue.state)
        assertEquals(1, queue.queuedCount)
        assertNull(queue.beginNext(30_000))

        queue.open(episode(2), 30_000)
        assertEquals(episode(1).key, queue.beginNext(61_000)?.key)
        assertEquals(SendOutcome.QUEUED_ONE_SENT, queue.finish(success = true, now = 61_100))
        queue.open(episode(1), 62_000)
        assertEquals(TimingState.SENT, queue.state)
        assertEquals(0, queue.queuedCount)
    }

    @Test
    fun `sending again carries what was already sent`() {
        val queue = queue()
        queue.open(episode(1), 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 0)
        queue.requestSend(1450.0, 0)
        queue.beginNext(0)
        queue.finish(success = true, now = 1)

        queue.mark(TimingSegment.ENDING, TimingEdge.START, 1326.0, 2)
        assertEquals(TimingState.NEW, queue.state)
        queue.requestSend(1450.0, 3)
        val url = TimingBankProtocol.sendUrl("https://exemplo/exec", queue.beginNext(3)!!)
        assertTrue(url, "&ai=51" in url && "&ei=1326" in url)
        assertEquals(SendOutcome.SENT, queue.finish(success = true, now = 4))
    }

    @Test
    fun `change during the flight is not reported as sent`() {
        val queue = queue()
        queue.open(episode(1), 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 0)
        queue.requestSend(1450.0, 0)
        queue.beginNext(0)
        queue.adjust(TimingSegment.OPENING, TimingEdge.START, 1, 1)
        queue.finish(success = true, now = 2)
        assertEquals(TimingState.NEW, queue.state)
        assertEquals(52, queue.marks.opening.start)
    }

    @Test
    fun `clear also removes what was saved`() {
        val queue = queue()
        queue.open(episode(1), 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 0)
        queue.flush(700)
        assertEquals(1, disk.saved.size)
        queue.clear(800)
        queue.flush(1500)
        assertTrue(disk.saved.isEmpty())
        queue.open(episode(2), 1600)
        queue.open(episode(1), 1700)
        assertTrue(queue.marks.isEmpty)
    }

    @Test
    fun `queue of a previous session waits for startup and then goes out`() {
        queue().apply {
            open(episode(3), 0)
            mark(TimingSegment.OPENING, TimingEdge.START, 45.0, 0)
            requestSend(1450.0, 0)
        }
        val second = queue(startedAt = 5_000)
        second.open(episode(3), 5_000)
        assertEquals(45, second.marks.opening.start)
        assertEquals(TimingState.QUEUED, second.state)
        assertNull(second.beginNext(5_100))
        val url = TimingBankProtocol.sendUrl("https://exemplo/exec", second.beginNext(25_000)!!)
        assertTrue(url, "&t=1&e=3" in url && "&ai=45" in url && "&dur=1450" in url)
        assertTrue(url, "Kamen%20Rider%20Kuuga" in url)
        assertEquals(SendOutcome.QUEUED_ONE_SENT, second.finish(success = true, now = 25_100))
        assertEquals(TimingState.SENT, second.state)
    }

    @Test
    fun `copy from previous episode and refuse inverted or empty`() {
        val queue = queue()
        queue.open(episode(1), 0)
        assertEquals(SendRequest.NOTHING_MARKED, queue.requestSend(1450.0, 0))
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 100.0, 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.END, 90.0, 0)
        assertEquals(SendRequest.INVERTED, queue.requestSend(1450.0, 0))
        queue.open(episode(2), 1)
        assertEquals(episode(1).key, queue.copySource)
        queue.copyPrevious(2)
        assertEquals(100, queue.marks.opening.start)
        queue.setAbsent(TimingSegment.RECAP, true, 3)
        assertTrue(queue.marks.recap.absent)
    }

    @Test
    fun `without a link only the save has a time`() {
        val queue = queue()
        queue.open(episode(1), 0)
        queue.mark(TimingSegment.OPENING, TimingEdge.START, 51.0, 0)
        queue.requestSend(1450.0, 0)
        assertNull(queue.nextWakeAt(canSend = false))
        assertEquals(0L, queue.nextWakeAt(canSend = true))
        queue.mark(TimingSegment.RECAP, TimingEdge.START, 5.0, 1_000)
        assertEquals(1_600L, queue.nextWakeAt(canSend = false))
        assertFalse(queue.isSendingCurrent)
    }
}
