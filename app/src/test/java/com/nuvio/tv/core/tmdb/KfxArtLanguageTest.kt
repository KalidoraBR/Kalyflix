package com.nuvio.tv.core.tmdb

import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbImage
import com.nuvio.tv.data.remote.api.TmdbImagesResponse
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.Response

class KfxArtLanguageTest {
    private fun logo(path: String, language: String?, region: String?) =
        TmdbImage(filePath = path, iso6391 = language, iso31661 = region)

    /** O caso de "Arquivo X": quatro logos de Portugal antes do unico do Brasil. */
    private suspend fun order(language: String): List<String> {
        val api = mockk<TmdbApi>()
        coEvery { api.getTvImages(any(), any(), any()) } returns Response.success(
            TmdbImagesResponse(
                logos = listOf(
                    logo("/pt1.png", "pt", "PT"), logo("/pt2.png", "pt", "PT"), logo("/en.png", "en", "US"),
                    logo("/es.png", "es", "ES"), logo("/br.png", "pt", "BR"), logo("/nada.png", null, null)
                )
            )
        )
        return TmdbService(api).kfxArtChoices("tmdb:4087", "series", null, language).logos.map { it.url.substringAfterLast('/') + "=" + it.language }
    }

    @Test
    fun `brazilian art comes first and the portuguese one last`() = runTest {
        assertEquals(listOf("br.png=pt-BR", "en.png=en", "nada.png=", "pt1.png=pt-PT", "pt2.png=pt-PT", "es.png=es"), order("pt-br"))
    }

    @Test
    fun `portuguese without a country keeps every portuguese art first`() = runTest {
        assertEquals(listOf("pt1.png=pt-PT", "pt2.png=pt-PT", "br.png=pt-BR", "en.png=en", "nada.png=", "es.png=es"), order("pt"))
    }
}
