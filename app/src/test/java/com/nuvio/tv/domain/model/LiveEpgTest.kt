package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class LiveEpgTest {
    private fun epg(vararg names: String) = LiveEpg(
        names.map { EpgChannel("$it.br", listOf(it), EpgSchedule.of(listOf(EpgProgram(0, 100, it)))) }
    )

    private fun LiveEpg.match(name: String) = schedule(name)?.get(0)?.title

    @Test
    fun `xmltv times`() {
        assertEquals(Instant.parse("2025-12-25T17:00:00Z").toEpochMilli(), parseXmltvTime("20251225140000 -0300"))
        assertEquals(Instant.parse("2024-02-29T23:30:00Z").toEpochMilli(), parseXmltvTime("20240301010000 +0130"))
        assertEquals(Instant.parse("2026-01-01T00:05:00Z").toEpochMilli(), parseXmltvTime("20260101000500"))
        assertNull(parseXmltvTime("amanha de manha"))
        assertNull(parseXmltvTime("2025"))
    }

    @Test
    fun `schedule finds now and next and fixes overlaps`() {
        val schedule = EpgSchedule.of(
            listOf(EpgProgram(200, 300, "c"), EpgProgram(0, 120, "a"), EpgProgram(100, 200, "b"), EpgProgram(400, 400, "vazio"))
        )
        assertEquals(3, schedule.size)
        assertEquals("a", schedule.at(99)?.title)
        assertEquals("b", schedule.at(100)?.title)
        assertEquals("c", schedule.nextAfter(150)?.title)
        assertNull(schedule.at(300))
        assertNull(schedule.nextAfter(250))
        assertEquals(listOf("b", "c"), schedule.between(150, 201).map { it.title })
    }

    @Test
    fun `names match without quality accents or country`() {
        val epg = epg("SporTV 2", "SporTV", "Globo News", "Canal Sony", "TV Brasil", "Record TV")
        assertEquals("SporTV 2", epg.match("SPORTV2 FHD"))
        assertEquals("SporTV", epg.match("BR: SporTV HD"))
        assertEquals("Globo News", epg.match("GloboNews [4K]"))
        assertEquals("Canal Sony", epg.match("Sony"))
        assertEquals("Canal Sony", epg.match("Sony Channel HD"))
        assertEquals("Record TV", epg.match("Record TV Paulista"))
        assertEquals("Record TV", epg.match("TV Cidade - RecordTV"))
    }

    @Test
    fun `doubtful names stay without a schedule`() {
        val epg = epg("Mega", "Pro TV", "Discovery Kids", "Discovery Turbo", "Warner Channel")
        assertNull(epg.match("Megamente"))
        assertNull(epg.match("Pro TV 2"))
        assertNull(epg.match("Discovery"))
        assertNull(epg.match("Warner Channel Friends 24h"))
        assertNull(epg.match("Dragon Ball Super"))
        assertNull(epg.match("HD"))
    }

    @Test
    fun `ids give a name when the file has none`() {
        assertEquals("Cartoonito", epgIdToName("Sao.Paulo/SP..Cartoonito.br"))
        assertEquals("Globo RJ", epgIdToName("Globo.RJ.br"))
    }

    @Test
    fun `the fullest file wins for the same channel`() {
        val short = EpgChannel("SBT.br", listOf("SBT"), EpgSchedule.of(listOf(EpgProgram(0, 10, "curta"))))
        val full = EpgChannel("SBT2.br", listOf("SBT"), EpgSchedule.of(listOf(EpgProgram(0, 10, "cheia"), EpgProgram(10, 20, "x"))))
        assertEquals("cheia", LiveEpg(listOf(short, full)).match("SBT RJ"))
    }
}
