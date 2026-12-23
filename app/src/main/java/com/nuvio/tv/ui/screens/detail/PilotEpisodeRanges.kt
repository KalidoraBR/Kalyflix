package com.nuvio.tv.ui.screens.detail

private const val PILOT_EPISODES_PER_RANGE = 100

/** Temporada com mais de 100 episodios: 1–100, 101–200... Senao, lista vazia. */
internal fun pilotEpisodeRangesOf(episodes: List<com.nuvio.tv.domain.model.Video>): List<IntRange> {
    val numbers = episodes.mapNotNull { it.episode }.filter { it > 0 }
    if (numbers.size <= PILOT_EPISODES_PER_RANGE) return emptyList()
    val max = numbers.max()
    val min = numbers.min()
    val firstStart = ((min - 1) / PILOT_EPISODES_PER_RANGE) * PILOT_EPISODES_PER_RANGE + 1
    return (firstStart..max step PILOT_EPISODES_PER_RANGE)
        .map { start -> start until start + PILOT_EPISODES_PER_RANGE }
        .filter { range -> numbers.any { it in range } }
}
