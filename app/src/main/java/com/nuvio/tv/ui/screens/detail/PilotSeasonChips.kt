package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NuvioTheme

// KALYFLIX PILOTO: botoes de grupo de temporadas e de faixa de episodios,
// trazidos da tela de temporadas do Legacy Kalidora (lista 5).

data class PilotSeasonGroup(val label: String, val seasons: List<Int>)

private const val PILOT_SEASONS_PER_GROUP = 10
private const val PILOT_EPISODES_PER_RANGE = 100

/** Mais de 10 temporadas: T1–10, T11–20... e Especiais. Senao, lista vazia. */
internal fun pilotSeasonGroupsOf(seasons: List<Int>): List<PilotSeasonGroup> {
    val regular = seasons.filter { it > 0 }.sorted()
    if (regular.size <= PILOT_SEASONS_PER_GROUP) return emptyList()
    val groups = regular.chunked(PILOT_SEASONS_PER_GROUP).map { chunk ->
        val label = if (chunk.size == 1) "T${chunk.first()}" else "T${chunk.first()}–${chunk.last()}"
        PilotSeasonGroup(label, chunk)
    }
    val specials = seasons.filter { it == 0 }
    return if (specials.isEmpty()) groups else groups + PilotSeasonGroup("Especiais", specials)
}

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

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun PilotSeasonChips(
    groups: List<PilotSeasonGroup>,
    selectedGroup: PilotSeasonGroup?,
    onGroupSelected: (PilotSeasonGroup) -> Unit,
    ranges: List<IntRange>,
    selectedRange: IntRange?,
    onRangeSelected: (IntRange) -> Unit,
    downFocusRequester: FocusRequester
) {
    val showGroups = groups.size > 1
    val showRanges = ranges.size > 1
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (showGroups) {
            items(groups, key = { "g_" + it.label }) { group ->
                PilotChip(
                    label = group.label,
                    selected = group == selectedGroup,
                    onClick = { onGroupSelected(group) },
                    downFocusRequester = downFocusRequester
                )
            }
        }
        if (showGroups && showRanges) {
            item(key = "sep") { Box(Modifier.width(18.dp)) }
        }
        if (showRanges) {
            items(ranges, key = { "r_" + it.first }) { range ->
                PilotChip(
                    label = "${range.first}–${range.last}",
                    selected = range == selectedRange,
                    onClick = { onRangeSelected(range) },
                    downFocusRequester = downFocusRequester
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PilotChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    downFocusRequester: FocusRequester
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Card(
        onClick = onClick,
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .focusProperties { down = downFocusRequester },
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(
            containerColor = if (selected) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f),
            focusedContainerColor = Color.White
        ),
        scale = CardDefaults.scale(focusedScale = 1f)
    ) {
        Text(
            text = label,
            color = if (focused) Color.Black else Color.White,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
        )
    }
}
