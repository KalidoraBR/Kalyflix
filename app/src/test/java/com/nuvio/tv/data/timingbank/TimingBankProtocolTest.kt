package com.nuvio.tv.data.timingbank

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimingBankProtocolTest {
    @Test
    fun `times come as minutes and seconds even when the sheet adds an hour field`() {
        assertEquals(90, TimingBankProtocol.parseTime("01:30"))
        assertEquals(90, TimingBankProtocol.parseTime("01:30:00"))
        assertEquals(3_690, TimingBankProtocol.parseTime("01:01:30"))
        assertEquals(5_400, TimingBankProtocol.parseTime("90:00"))
        assertEquals(73, TimingBankProtocol.parseTime("'01:13"))
        listOf("", "abc", "1:75", "1", "1:2:3:4").forEach { assertNull(it, TimingBankProtocol.parseTime(it)) }
    }

    @Test
    fun `send url carries every field in the bank's names`() {
        val item = SavedTiming(
            key = EpisodeKey("tt1", 2, 5), seriesName = "Ação & Cia", tmdbId = 99, tmdbSeason = 1, tmdbEpisode = 30,
            marks = TimingMarks(
                opening = SegmentMark(start = 10, end = 100),
                recap = SegmentMark(absent = true),
                ending = SegmentMark(start = 1300)
            ),
            durationSeconds = 1450
        )
        assertEquals(
            "https://x/exec?action=receber_do_player&origem=Legacy&imdb=tt1&serie=A%C3%A7%C3%A3o%20%26%20Cia" +
                "&t=2&e=5&tmdb=99&tt=1&te=30&ai=10&af=100&ei=1300&rn=1&dur=1450",
            TimingBankProtocol.sendUrl("https://x/exec", item)
        )
        assertTrue(TimingBankProtocol.importUrl("https://x/exec?k=1").endsWith("?k=1&action=import_to_app"))
    }

    @Test
    fun `success needs the bank's own answer`() {
        assertTrue(TimingBankProtocol.isSuccess(200, """{"success":true}"""))
        assertFalse(TimingBankProtocol.isSuccess(200, """{"success":false}"""))
        assertFalse(TimingBankProtocol.isSuccess(200, "<html>login</html>"))
        assertFalse(TimingBankProtocol.isSuccess(500, """{"success":true}"""))
    }

    @Test
    fun `episode timings are found by tmdb numbering and by imdb`() {
        val bank = TimingBankProtocol.parseTimings(
            """{"success":true,"series":[{"tmdbId":7,"imdbId":"tt7"}],"fixedTimings":[],
               "episodes":[{"tmdbId":"7","season":"1","number":"4",
                 "opening":{"start":"00:10","end":"01:40"},"recap":null,"ending":{"start":"22:00","end":"21:00"}}]}"""
        )!!
        val byImdb = bank.intervals(TimingEpisode(EpisodeKey("tt7", 1, 4)))
        assertEquals(1, byImdb.size)
        assertEquals(10.0, byImdb.single().startTime, 0.0)
        assertEquals("op", byImdb.single().type)
        // O catalogo chama de 2x1, o TMDB de 1x4: vale o par do TMDB.
        val renumbered = TimingEpisode(EpisodeKey("tt7", 2, 1), tmdbId = 7, tmdbSeason = 1, tmdbEpisode = 4)
        assertEquals(1, bank.intervals(renumbered).size)
        assertTrue(bank.intervals(TimingEpisode(EpisodeKey("tt7", 1, 5))).isEmpty())
    }

    @Test
    fun `link must be http and may be cleared`() {
        assertEquals("https://x/exec", TimingBankProtocol.normalizeUrl("  https://x/exec \n"))
        assertEquals("", TimingBankProtocol.normalizeUrl("  "))
        assertNull(TimingBankProtocol.normalizeUrl("x.com"))
    }
}
