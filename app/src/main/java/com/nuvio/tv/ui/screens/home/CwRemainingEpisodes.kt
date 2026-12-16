package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.core.util.isEpisodeReleaseAired
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Kalyflix (vindo do Legacy Kalidora): quantos episodios faltam a partir do
 * cartao do Continuar assistindo, mostrado num quadradinho no canto do cartao.
 *
 * Regras:
 * - conta so PARA FRENTE (o que vem depois do episodio do cartao); no "A seguir"
 *   o proprio episodio do cartao tambem conta;
 * - especiais (temporada 0) ficam de fora;
 * - episodio que ainda nao foi ao ar nao conta;
 * - numa serie que tem datas, episodio SEM data nao conta (o TMDB lista
 *   temporadas futuras sem data, como a "temporada 2" de King-Ohger);
 * - numeracao corrida do Trakt (Bleach "T1E336" contra uma lista dividida em
 *   temporadas): se o episodio nao existe na temporada 1, conta pela posicao.
 */
object CwRemainingEpisodes {
    private val _counts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val counts: StateFlow<Map<String, Int>> = _counts

    fun key(contentId: String, season: Int?, episode: Int?): String = "$contentId|${season ?: 0}|${episode ?: 0}"

    internal fun record(contentId: String, season: Int?, episode: Int?, videos: List<CwVideoSummary>, includeCard: Boolean) {
        val n = count(videos, season ?: return, episode ?: return, includeCard) ?: return
        val k = key(contentId, season, episode)
        _counts.update { if (it[k] == n) it else it + (k to n) }
    }

    internal fun count(videos: List<CwVideoSummary>, season: Int, episode: Int, includeCard: Boolean): Int? {
        if (season <= 0 || episode <= 0) return null
        val eps = videos.filter { (it.season ?: 0) > 0 && (it.episode ?: 0) > 0 }
        if (eps.isEmpty()) return null
        val hasDates = eps.any { isEpisodeReleaseAired(it.released) != null }
        fun released(v: CwVideoSummary): Boolean = when (isEpisodeReleaseAired(v.released)) {
            true -> true
            false -> false
            null -> !hasDates
        }
        val exists = eps.any { it.season == season && it.episode == episode }
        val maxInSeason = eps.filter { it.season == season }.maxOfOrNull { it.episode ?: 0 } ?: 0
        var total = 0
        if (!exists && season == 1 && episode > maxInSeason) {
            val ordered = eps.sortedWith(compareBy({ it.season }, { it.episode }))
            ordered.forEachIndexed { i, v ->
                val pos = i + 1
                if (pos == episode) { if (includeCard) total++; return@forEachIndexed }
                if (pos > episode && released(v)) total++
            }
            return total
        }
        for (v in eps) {
            val s = v.season ?: continue
            val e = v.episode ?: continue
            if (s == season && e == episode) { if (includeCard) total++; continue }
            if (!released(v)) continue
            if (s > season || (s == season && e > episode)) total++
        }
        return total
    }
}
