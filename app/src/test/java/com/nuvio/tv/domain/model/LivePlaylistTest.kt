package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

class LivePlaylistTest {
    private fun m3u(text: String, max: Int = 100) = parseM3u(StringReader(text), "http://lista.test/a/lista.m3u", max)

    @Test
    fun `m3u reads names groups logos and headers`() {
        val result = m3u(
            "\uFEFF#EXTM3U url-tvg=\"http://guia.test/epg.xml.gz\"\n" +
                "#EXTINF:-1 tvg-id=\"globo.br\" tvg-logo=\"http://l.test/g.png\" group-title=\"Abertos, SP\",Globo SP\n" +
                "#EXTVLCOPT:http-user-agent=Teste\nhttp://s.test/1.ts\n" +
                "#EXTINF:-1,Sem grupo\ncanal/2.m3u8|Referer=http%3A%2F%2Fx.test\n" +
                "#EXTINF:-1 group-title=\"Filmes\",Um filme\nhttp://s.test/movie/u/p/9.mkv\n"
        )!!
        assertEquals("http://guia.test/epg.xml.gz", result.epgUrl)
        assertEquals(listOf("Globo SP", "Sem grupo"), result.channels.map { it.name })
        val globo = result.channels[0]
        assertEquals("Abertos, SP", globo.group)
        assertEquals("globo.br", globo.epgId)
        assertEquals("Teste", globo.headers["User-Agent"])
        val other = result.channels[1]
        assertEquals("http://lista.test/a/canal/2.m3u8", other.urls.single())
        assertEquals("http://x.test", other.headers["Referer"])
        assertNull(other.group)
    }

    @Test
    fun `m3u keeps the id when only the address changes and splits twins`() {
        fun id(url: String) = m3u("#EXTM3U\n#EXTINF:-1 tvg-id=\"a\",A\n$url\n")!!.channels.single().id
        assertEquals(id("http://s.test/1"), id("http://s.test/2"))
        assertFalse(id("http://s.test/segredo").contains("segredo"))
        val twins = m3u("#EXTM3U\n#EXTINF:-1 tvg-id=\"a\",A\nhttp://s.test/1\n#EXTINF:-1 tvg-id=\"a\",A\nhttp://s.test/2\n")!!
        assertEquals(2, twins.channels.map { it.id }.distinct().size)
    }

    @Test
    fun `a web page or a single video is not a list`() {
        assertNull(m3u("<!DOCTYPE html>\n<html></html>"))
        assertNull(m3u("#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n"))
        assertNull(m3u(""))
        assertEquals(0, m3u("#EXTM3U\n")!!.channels.size)
    }

    @Test
    fun `m3u stops at the limit but counts everything`() {
        val result = m3u("#EXTM3U\n" + (1..30).joinToString("") { "#EXTINF:-1,C$it\nhttp://s.test/$it\n" }, max = 10)!!
        assertEquals(10, result.channels.size)
        assertEquals(30, result.total)
    }

    @Test
    fun `attribute ignores names inside other values`() {
        assertEquals("certo", m3uAttribute("#EXTINF:-1 tvg-name=\"group-title=errado x\" group-title=\"certo\",N", "group-title"))
        assertNull(m3uAttribute("#EXTINF:-1 tvg-id=\"\",N", "tvg-id"))
    }

    @Test
    fun `addresses are normalized`() {
        assertEquals("http://s.tv:8080", normalizeXtreamServer(" s.tv:8080/ "))
        assertEquals("https://s.tv", normalizeXtreamServer("HTTPS://s.tv/player_api.php?username=a"))
        assertEquals("http://s.tv/l.m3u?a=1", normalizePlaylistUrl("s.tv/l.m3u?a=1"))
        listOf("", "nao e link", "ftp://s.tv/a", "http://").forEach { assertNull(it, normalizePlaylistUrl(it)) }
    }

    @Test
    fun `xtream account states`() {
        fun state(info: String) = parseXtreamAccount(StringReader("{\"server_info\":{\"a\":[1]},\"user_info\":{$info}}"), 1_000_000L)?.state
        assertEquals(XtreamAccountState.ACTIVE, state("\"auth\":1,\"status\":\"Active\",\"exp_date\":null,\"active_cons\":\"0\",\"max_connections\":\"1\""))
        assertEquals(XtreamAccountState.FULL, state("\"auth\":1,\"status\":\"Active\",\"active_cons\":\"1\",\"max_connections\":\"1\""))
        assertEquals(XtreamAccountState.EXPIRED, state("\"auth\":1,\"status\":\"Active\",\"exp_date\":\"500\""))
        assertEquals(XtreamAccountState.REFUSED, state("\"auth\":0"))
        assertEquals(XtreamAccountState.REFUSED, state("\"auth\":1,\"status\":\"Banned\""))
        fun formats(list: String) = parseXtreamAccount(StringReader("{\"user_info\":{\"auth\":1,\"allowed_output_formats\":$list}}"), 0L)!!.formats
        assertEquals(listOf("ts", "m3u8"), formats("[\"ts\",\"rtmp\"]"))
        assertEquals(listOf("m3u8", "ts"), formats("[\"ts\",\"m3u8\"]"))
        assertEquals(listOf("m3u8", "ts"), formats("null"))
        assertNull(parseXtreamAccount(StringReader("{\"ok\":1}"), 0L))
        assertNull(parseXtreamAccount(StringReader("[]"), 0L))
    }

    @Test
    fun `xtream channels follow the category order`() {
        val categories = parseXtreamCategories(StringReader("[{\"category_id\":\"7\",\"category_name\":\"Abertos\"},{\"category_id\":2,\"category_name\":\"Esportes\"}]"))
        val list = LivePlaylist("x", "Minha", LivePlaylistKind.XTREAM, "http://s.tv", "u ser", "p/w")
        val channels = parseXtreamChannels(
            StringReader("[{\"stream_id\":5,\"name\":\"ESPN\",\"category_id\":\"2\",\"stream_icon\":null},{\"stream_id\":\"9\",\"name\":\"Globo\",\"category_id\":\"7\",\"epg_channel_id\":\"globo.br\"},{\"name\":\"sem id\"}]"),
            categories, 100, { list.xtreamStreamUrls(it) }
        )!!
        assertEquals(listOf("Globo", "ESPN"), channels.map { it.name })
        assertEquals("http://s.tv/live/u%20ser/p%2Fw/9.m3u8", channels[0].urls.first())
        val live = channels[0].toLiveChannel(list)
        assertEquals("globo.br", live.epgId)
        assertTrue(live.isPlaylist)
        assertFalse(live.toString().contains("p%2Fw"))
        assertFalse(list.toString().contains("p/w"))
        assertNull(parseXtreamChannels(StringReader("{\"user_info\":{\"auth\":0}}"), categories, 10, { list.xtreamStreamUrls(it) }))
    }

    @Test
    fun `health follows the sample`() {
        assertEquals(LiveHealthState.OFFLINE, liveHealthOf(0, 5).state)
        assertEquals(LiveHealthState.PARTIAL, liveHealthOf(2, 5).state)
        assertEquals(LiveHealthState.ONLINE, liveHealthOf(3, 5).state)
        assertEquals(LiveHealthState.ONLINE, liveHealthOf(1, 1).state)
        assertEquals(5, liveSample((1..2000).toList(), 5).distinct().size)
        assertEquals(listOf(1, 2), liveSample(listOf(1, 2), 5))
        assertNotNull(liveSample((1..6).toList(), 5))
    }

    @Test
    fun `own schedule wins over the public one`() {
        fun schedule(title: String) = EpgSchedule.of(listOf(EpgProgram(0, 100, title)))
        val public = LiveEpg(listOf(EpgChannel("Globo.br", listOf("Globo"), schedule("publica"))))
        val both = public.withOwn(mapOf("kfxlist:a" to mapOf("g1" to schedule("propria"))))
        fun channel(base: String, id: String?) = LiveChannel("1", "tv", "Globo", addonBaseUrl = base, addonName = "", epgId = id)
        assertEquals("propria", both.schedule(channel("kfxlist:a", "G1"))?.at(50)?.title)
        assertEquals("publica", both.schedule(channel("kfxlist:a", "outro"))?.at(50)?.title)
        assertEquals("publica", both.schedule(channel("http://addon", null))?.at(50)?.title)
    }
}
