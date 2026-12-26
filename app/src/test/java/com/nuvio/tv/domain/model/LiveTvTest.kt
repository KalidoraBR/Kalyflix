package com.nuvio.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvTest {
    private fun catalog(type: String, id: String, vararg extra: CatalogExtra, name: String = id) =
        CatalogDescriptor(type = ContentType.fromString(type), rawType = type, id = id, name = name, extra = extra.toList())

    private fun addon(vararg catalogs: CatalogDescriptor, prefixes: List<String> = emptyList()) = Addon(
        id = "a", name = "Canais", version = "1", description = null, logo = null, baseUrl = "http://a",
        catalogs = catalogs.toList(), types = emptyList(), resources = emptyList(), idPrefixes = prefixes
    )

    private fun channel(id: String, group: String? = null) =
        LiveChannel(id = id, type = "tv", name = id, group = group, addonBaseUrl = "http://a", addonName = "Canais")

    @Test
    fun `channel catalogs leave home and other catalogs stay`() {
        val addon = addon(catalog("movie", "m"), catalog("tv", "t"), catalog("channel", "c"), catalog("IPTV", "i"))
        assertEquals(listOf("m"), addon.withoutLiveCatalogs().catalogs.map { it.id })
        assertEquals(listOf("t", "c", "i"), addon.liveCategories().map { it.catalogId })
    }

    @Test
    fun `tv from an add-on that only knows title ids is a series catalog`() {
        val addon = addon(catalog("tv", "t"), prefixes = listOf("tt", "tmdb:"))
        assertSame(addon, addon.withoutLiveCatalogs())
        assertTrue(addon.liveCategories().isEmpty())
        assertFalse(addon(catalog("tv", "t"), prefixes = listOf("tt", "iptv:")).liveCategories().isEmpty())
    }

    @Test
    fun `genres become categories`() {
        val genre = CatalogExtra("genre", options = listOf("Abertos", "Esportes"))
        val open = addon(catalog("tv", "t", genre, CatalogExtra("skip"), name = "Todos")).liveCategories()
        assertEquals(listOf("Todos", "Abertos", "Esportes"), open.map { it.title })
        assertEquals(mapOf("genre" to "Esportes"), open.last().extraArgs)
        assertTrue(open.all { it.supportsSkip })
        assertNull(open.last().subtitle)

        val required = addon(catalog("tv", "t", genre.copy(isRequired = true))).liveCategories()
        assertEquals(listOf("Abertos", "Esportes"), required.map { it.title })
    }

    @Test
    fun `catalogs that cannot be asked are left out`() {
        assertTrue(addon(catalog("tv", "s", CatalogExtra("search", isRequired = true))).liveCategories().isEmpty())
        assertTrue(addon(catalog("tv", "g", CatalogExtra("genre", isRequired = true))).liveCategories().isEmpty())
        assertTrue(addon(catalog("tv", "r", CatalogExtra("region", isRequired = true))).liveCategories().isEmpty())
        val withDefault = CatalogExtra("region", isRequired = true, defaultValue = "br")
        assertEquals(mapOf("region" to "br"), addon(catalog("tv", "r", withDefault)).liveCategories().single().extraArgs)
    }

    @Test
    fun `sections follow the groups in order with loose channels last`() {
        val list = listOf(
            channel("1", "B"), channel("2"), channel("3", "A"), channel("4", "B"), channel("5", "A"), channel("6")
        )
        val sections = liveSections(list, splitByGroup = true)
        assertEquals(listOf("B", "A", null), sections.map { it.title })
        assertEquals(1, liveSections(list, splitByGroup = false).size)
        assertEquals(1, liveSections(listOf(channel("1", "A"), channel("2", "B")), splitByGroup = true).size)
        assertEquals(1, liveGridIndex(sections, "tv|1"))
        assertEquals(4, liveGridIndex(sections, "tv|3"))
        assertEquals(7, liveGridIndex(sections, "tv|2"))
        assertEquals(-1, liveGridIndex(sections, "tv|9"))
        assertEquals(1, liveGridIndex(liveSections(list, false), "tv|2"))
    }

    @Test
    fun `zapping wraps around the list`() {
        val list = listOf(channel("1"), channel("2"), channel("3"))
        assertEquals("2", liveZapTarget(list, "tv|1", 1)?.id)
        assertEquals("3", liveZapTarget(list, "tv|1", -1)?.id)
        assertEquals("1", liveZapTarget(list, "tv|3", 1)?.id)
        assertEquals("1", liveZapTarget(list, "tv|x", 1)?.id)
        assertNull(liveZapTarget(emptyList(), "tv|1", 1))
    }
}
