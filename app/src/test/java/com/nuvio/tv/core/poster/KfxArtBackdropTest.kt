package com.nuvio.tv.core.poster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KfxArtBackdropTest {
    @Test
    fun `chosen backdrop is found by any id of the title and can go back to the original`() {
        val before = KfxArt.version.value
        KfxArt.setBackdrop("tmdb-backdrop-test", "tt-backdrop-test", "https://img/b.jpg")
        assertEquals("https://img/b.jpg", KfxArt.backdrop("tmdb-backdrop-test"))
        assertEquals("https://img/b.jpg", KfxArt.backdrop("other", "tt-backdrop-test"))
        assertNull(KfxArt.poster("tmdb-backdrop-test"))
        assertNull(KfxArt.logo("tmdb-backdrop-test"))

        KfxArt.setBackdrop("tmdb-backdrop-test", "tt-backdrop-test", null)
        assertNull(KfxArt.backdrop("tmdb-backdrop-test", "tt-backdrop-test"))
        assertEquals(before + 2, KfxArt.version.value)
    }
}
