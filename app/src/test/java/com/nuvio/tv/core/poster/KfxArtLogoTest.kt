package com.nuvio.tv.core.poster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KfxArtLogoTest {
    @Test
    fun `logo size belongs to one title and can go back to the general one`() {
        KfxArt.setLogoSize("tt9000001", null, 130)
        assertEquals(130, KfxArt.logoSize("tt9000001"))
        assertEquals(130, KfxArt.logoSize("tt9000001:1:2"))
        assertNull(KfxArt.logoSize("tt9000002"))
        KfxArt.setLogoSize("tt9000001", null, 400)
        assertEquals(KfxArt.LOGO_SIZE_MAX, KfxArt.logoSize("tt9000001"))
        KfxArt.setLogoSize("tt9000001", null, null)
        assertNull(KfxArt.logoSize("tt9000001"))
    }

    @Test
    fun `titles of the same anime service do not share art`() {
        KfxArt.setLogo("kitsu:244", null, "https://img/bleach.png")
        assertEquals("https://img/bleach.png", KfxArt.logo("kitsu:244"))
        assertNull(KfxArt.logo("kitsu:1"))
        KfxArt.setLogo("kitsu:244", null, null)
    }
}
