package com.nuvio.tv.core.poster

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.MetaPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Kalyflix (18/12): "Trocar arte" — poster e logo escolhidos a mao por titulo,
 * como o "Trocar arte" do Legacy. Guardado so nesta TV (SharedPreferences
 * "kalyflix_arte"), chaveado pelo id do titulo e tambem pelo IMDb, porque o
 * mesmo titulo aparece com id do addon, "tmdb:" ou "tt" conforme a tela.
 *
 * Aplicado no mesmo funil do poster personalizado (CustomPosterOverlay.kt):
 * fileiras de catalogo, Continuar assistindo, Biblioteca e a pagina do titulo.
 */
object KfxArt {
    private const val PREFS = "kalyflix_arte"
    private var prefs: SharedPreferences? = null
    private val posters = ConcurrentHashMap<String, String>()
    private val logos = ConcurrentHashMap<String, String>()
    private val backdrops = ConcurrentHashMap<String, String>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        for ((k, v) in p.all) {
            val url = v as? String ?: continue
            when {
                k.startsWith("p:") -> posters[k.substring(2)] = url
                k.startsWith("l:") -> logos[k.substring(2)] = url
                k.startsWith("b:") -> backdrops[k.substring(2)] = url
            }
        }
    }

    fun hasAny(): Boolean = posters.isNotEmpty() || logos.isNotEmpty() || backdrops.isNotEmpty()

    private fun keys(id: String?, imdbId: String?): List<String> =
        listOfNotNull(id, imdbId)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .flatMap { raw -> listOf(raw, raw.substringBefore(':')) }
            .filter { it.isNotEmpty() && it != "tmdb" && it != "movie" && it != "series" }
            .distinct()

    fun poster(id: String?, imdbId: String? = null): String? =
        if (posters.isEmpty()) null else keys(id, imdbId).firstNotNullOfOrNull { posters[it] }

    fun logo(id: String?, imdbId: String? = null): String? =
        if (logos.isEmpty()) null else keys(id, imdbId).firstNotNullOfOrNull { logos[it] }

    /** Banner de fundo. So a exibicao le daqui: a biblioteca e o progresso guardam sempre o original. */
    fun backdrop(id: String?, imdbId: String? = null): String? =
        if (backdrops.isEmpty()) null else keys(id, imdbId).firstNotNullOfOrNull { backdrops[it] }

    /** url null = volta ao original. */
    fun setBackdrop(id: String, imdbId: String?, url: String?) = set("b:", backdrops, id, imdbId, url)

    fun setPoster(id: String, imdbId: String?, url: String?) = set("p:", posters, id, imdbId, url)

    fun setLogo(id: String, imdbId: String?, url: String?) = set("l:", logos, id, imdbId, url)

    private fun set(prefix: String, map: ConcurrentHashMap<String, String>, id: String, imdbId: String?, url: String?) {
        val ed = prefs?.edit()
        for (k in keys(id, imdbId)) {
            if (url.isNullOrBlank()) { map.remove(k); ed?.remove(prefix + k) }
            else { map[k] = url; ed?.putString(prefix + k, url) }
        }
        ed?.apply()
        _version.value = _version.value + 1
    }
}

internal fun MetaPreview.withKfxArt(): MetaPreview {
    if (!KfxArt.hasAny()) return this
    val p = KfxArt.poster(id, imdbId)
    val l = KfxArt.logo(id, imdbId)
    if (p == null && l == null) return this
    return copy(
        poster = p ?: poster,
        rawPosterUrl = if (p != null) (rawPosterUrl ?: poster) else rawPosterUrl,
        logo = l ?: logo
    )
}

fun Meta.withKfxArt(): Meta {
    if (!KfxArt.hasAny()) return this
    val p = KfxArt.poster(id, imdbId)
    val l = KfxArt.logo(id, imdbId)
    val b = KfxArt.backdrop(id, imdbId)
    if (p == null && l == null && b == null) return this
    return copy(
        poster = p ?: poster,
        rawPosterUrl = if (p != null) (rawPosterUrl ?: poster) else rawPosterUrl,
        logo = l ?: logo,
        background = b ?: background
    )
}

internal fun LibraryEntry.withKfxArt(): LibraryEntry {
    if (!KfxArt.hasAny()) return this
    val p = KfxArt.poster(id, imdbId) ?: return this
    return copy(poster = p, rawPosterUrl = rawPosterUrl ?: poster)
}

internal fun com.nuvio.tv.ui.screens.home.ContinueWatchingItem.withKfxArt(): com.nuvio.tv.ui.screens.home.ContinueWatchingItem {
    if (!KfxArt.hasAny()) return this
    return when (this) {
        is com.nuvio.tv.ui.screens.home.ContinueWatchingItem.InProgress -> {
            val p = KfxArt.poster(progress.contentId) ?: return this
            copy(progress = progress.copy(poster = p), originalPoster = originalPoster ?: progress.poster)
        }
        is com.nuvio.tv.ui.screens.home.ContinueWatchingItem.NextUp -> {
            val p = KfxArt.poster(info.contentId) ?: return this
            copy(info = info.copy(poster = p), originalPoster = originalPoster ?: info.poster)
        }
    }
}
