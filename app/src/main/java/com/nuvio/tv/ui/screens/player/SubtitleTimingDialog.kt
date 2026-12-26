@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Subtitle
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.playerRadii
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val VISIBLE_CUE_ROWS = 5
private const val ROWS_ABOVE_CURRENT = 1
private val CUE_ROW_HEIGHT = 44.dp
private val CUE_ROW_SPACING = 6.dp
private val ASS_OVERRIDE_TAG_REGEX = Regex("""\{\\[^{}]*\}""")

/**
 * KALYFLIX: "Sincronizar pela fala" como no Legacy, num passo so. O video segue tocando, a lista abre na
 * fala deste instante, e o OK na fala que se ouve poe o comeco dela no momento do OK.
 */
@Composable
internal fun SubtitleTimingDialog(
    modifier: Modifier = Modifier,
    subtitleDelayMs: Int,
    selectedAddonSubtitle: Subtitle?,
    cues: List<SubtitleSyncCue>,
    openedAtMs: Long,
    errorMessage: String?,
    isLoadingCues: Boolean,
    onCueSelected: (SubtitleSyncCue) -> Unit
) {
    // Uma foto do momento em que abriu: a lista nao anda sozinha enquanto a pessoa escolhe.
    val anchorMs = remember(openedAtMs) { (openedAtMs - subtitleDelayMs).coerceAtLeast(0L) }
    val visibleCues = remember(cues, anchorMs) { selectAutoSyncVisibleCues(cues = cues, anchorTimeMs = anchorMs) }

    Column(
        modifier = modifier
            .fillMaxWidth(0.66f)
            .clip(RoundedCornerShape(playerRadii.lg))
            .background(Color(0xD9101010))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.subtitle_line_sync_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White
                )
                Text(
                    text = stringResource(R.string.subtitle_line_sync_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            if (selectedAddonSubtitle != null) {
                Text(
                    text = Subtitle.languageCodeToName(selectedAddonSubtitle.lang),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
        }
        when {
            !errorMessage.isNullOrBlank() -> Notice(errorMessage)
            selectedAddonSubtitle == null -> Notice(stringResource(R.string.subtitle_timing_select_addon_first))
            isLoadingCues -> Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LoadingIndicator(modifier = Modifier.size(NuvioTheme.spacing.xl))
                Text(
                    text = stringResource(R.string.subtitle_timing_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.7f)
                )
            }
            visibleCues.isEmpty() -> Notice(stringResource(R.string.subtitle_timing_no_lines_found))
            else -> CueList(visibleCues, currentCueIndex(visibleCues, anchorMs), onCueSelected)
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = Color(0xFFFFB37A),
        modifier = Modifier.padding(6.dp)
    )
}

@Composable
private fun CueList(cues: List<SubtitleSyncCue>, current: Int, onCueSelected: (SubtitleSyncCue) -> Unit) {
    val listState = rememberLazyListState((current - ROWS_ABOVE_CURRENT).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(cues) {
        listState.scrollToItem((current - ROWS_ABOVE_CURRENT).coerceAtLeast(0))
        repeat(5) {
            delay(40)
            if (runCatching { currentFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    LazyColumn(
        modifier = Modifier.height(CUE_ROW_HEIGHT * VISIBLE_CUE_ROWS + CUE_ROW_SPACING * (VISIBLE_CUE_ROWS - 1) + 4.dp),
        state = listState,
        contentPadding = PaddingValues(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(CUE_ROW_SPACING)
    ) {
        itemsIndexed(items = cues, key = { index, cue -> subtitleCueListItemKey(index, cue) }) { index, cue ->
            CueRow(cue, if (index == current) Modifier.focusRequester(currentFocus) else Modifier) { onCueSelected(cue) }
        }
    }
}

@Composable
private fun CueRow(cue: SubtitleSyncCue, modifier: Modifier, onClick: () -> Unit) {
    var isFocused by remember { mutableStateOf(false) }
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().onFocusChanged { isFocused = it.isFocused },
        colors = CardDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.07f),
            focusedContainerColor = Color.White
        ),
        shape = CardDefaults.shape(RoundedCornerShape(playerRadii.md)),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 1f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().height(CUE_ROW_HEIGHT).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatAutoSyncTimestamp(cue.startTimeMs),
                style = MaterialTheme.typography.labelLarge,
                color = if (isFocused) Color.Black.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.6f),
                modifier = Modifier.width(64.dp)
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.weight(1f)) {
                    Text(
                        text = sanitizeCuePreviewText(cue.text),
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.ContentOrLtr),
                        color = if (isFocused) Color.Black else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun sanitizeCuePreviewText(text: String): String {
    val cleaned = text
        .replace(ASS_OVERRIDE_TAG_REGEX, "")
        .replace("\\N", " / ")
        .replace("\\n", " / ")
        .replace(Regex("""\s*[\r\n]+\s*"""), " / ")
        .replace(Regex("""\s+"""), " ")
        .trim()
    return if (cleaned.isNotBlank()) cleaned else text.trim()
}

internal fun subtitleCueListItemKey(index: Int, cue: SubtitleSyncCue): String {
    return "$index:${cue.startTimeMs}:${cue.endTimeMs}:${cue.text.hashCode()}"
}

/** A fala que esta na tela; entre duas falas, a que acabou de passar. */
internal fun currentCueIndex(cues: List<SubtitleSyncCue>, anchorTimeMs: Long): Int =
    cues.indexOfLast { it.startTimeMs <= anchorTimeMs }.coerceAtLeast(0)

/** O tempo de ouvir a fala e apertar OK; numa fala curta, no maximo metade dela. Igual ao Legacy. */
private const val LINE_SYNC_REACTION_MS = 600L

/** O atraso que poe [cue] no instante [nowMs]. */
internal fun lineSyncDelayMs(nowMs: Long, cue: SubtitleSyncCue): Long =
    nowMs - cue.startTimeMs - ((cue.endTimeMs - cue.startTimeMs) / 2).coerceIn(0L, LINE_SYNC_REACTION_MS)

internal fun selectAutoSyncVisibleCues(
    cues: List<SubtitleSyncCue>,
    anchorTimeMs: Long,
    marginMs: Long = 180_000L,
    maxVisible: Int = 90
): List<SubtitleSyncCue> {
    if (cues.isEmpty()) return emptyList()
    val sorted = cues.sortedBy { it.startTimeMs }
    val lower = (anchorTimeMs - marginMs).coerceAtLeast(0L)
    val upper = anchorTimeMs + marginMs
    val inWindow = sorted.filter { cue -> cue.startTimeMs in lower..upper }
    if (inWindow.isNotEmpty()) {
        if (inWindow.size <= maxVisible) return inWindow
        val centerIndex = inWindow.indices.minByOrNull { index ->
            abs(inWindow[index].startTimeMs - anchorTimeMs)
        } ?: 0
        return takeCentered(inWindow, centerIndex, maxVisible)
    }

    val nearestIndex = sorted.indices.minByOrNull { index ->
        abs(sorted[index].startTimeMs - anchorTimeMs)
    } ?: 0
    return takeCentered(sorted, nearestIndex, maxVisible)
}

private fun takeCentered(
    items: List<SubtitleSyncCue>,
    centerIndex: Int,
    maxVisible: Int
): List<SubtitleSyncCue> {
    if (items.size <= maxVisible) return items
    val half = maxVisible / 2
    var start = (centerIndex - half).coerceAtLeast(0)
    val end = (start + maxVisible).coerceAtMost(items.size)
    if (end - start < maxVisible) {
        start = (end - maxVisible).coerceAtLeast(0)
    }
    return items.subList(start, end)
}
