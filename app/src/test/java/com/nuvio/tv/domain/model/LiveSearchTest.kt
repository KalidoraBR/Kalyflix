package com.nuvio.tv.domain.model

import com.nuvio.tv.data.livetv.LiveTvStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSearchTest {
    private fun channel(name: String, addon: String = "A") =
        LiveChannel(id = name, type = "tv", name = name, addonBaseUrl = "https://$addon", addonName = addon)

    @Test
    fun `search ignores case and accents and needs every word`() {
        val list = listOf("TV Globo S\u00e3o Paulo", "GloboNews", "Record").map { channel(it) }
        assertEquals(listOf("TV Globo S\u00e3o Paulo", "GloboNews"), liveSearch(list, "GL\u00d3BO").map { it.name })
        assertEquals(listOf("TV Globo S\u00e3o Paulo"), liveSearch(list, "sao globo").map { it.name })
        assertEquals(list, liveSearch(list, "  "))
        assertTrue(liveSearch(list, "sbt").isEmpty())
    }

    @Test
    fun `recents keep the last opened first, without repeating, per add-on`() {
        var list = emptyList<LiveChannel>()
        for (c in listOf(channel("1"), channel("2"), channel("1", "B"), channel("1"))) list = LiveTvStore.withRecent(list, c)
        assertEquals(listOf("1"), list.filter { it.addonName == "B" }.map { it.name })
        assertEquals(listOf("1", "2"), list.filter { it.addonName == "A" }.map { it.name })
        repeat(30) { list = LiveTvStore.withRecent(list, channel("x$it")) }
        assertEquals(20, list.count { it.addonName == "A" })
        assertEquals(1, list.count { it.addonName == "B" })
    }
}
