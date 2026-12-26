package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.ui.theme.LocalNovoLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.timingbank.SendOutcome
import com.nuvio.tv.data.timingbank.SendRequest
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.data.timingbank.TimingEdge
import com.nuvio.tv.data.timingbank.TimingMarks
import com.nuvio.tv.data.timingbank.TimingSegment
import com.nuvio.tv.data.timingbank.TimingState
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.theme.novoOr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** O atalho ao pausar so aparece no comeco do episodio, onde estao recap e abertura. */
private const val SHORTCUT_UNTIL_MS = 600_000L
private const val NOTICE_MS = 4_000L

private val InkText = Color(0xFF121212)
private val PanelText = Color(0xFFF3F2EF)
private val WarningText = Color(0xFFFFBE46)

internal val TimingSegment.color: Color
    get() = when (this) {
        TimingSegment.OPENING -> Color(0.31f, 0.61f, 1f)
        TimingSegment.RECAP -> Color(1f, 0.75f, 0.20f)
        TimingSegment.ENDING -> Color(0.72f, 0.48f, 1f)
    }

/** Os trechos marcados, cada um na sua cor, um pouco acima da barra de progresso. */
internal fun Modifier.timingRanges(marks: TimingMarks, durationMs: Long): Modifier =
    if (marks.isEmpty || durationMs <= 0L) this else drawWithContent {
        drawContent()
        val height = 2.5.dp.toPx()
        TimingSegment.entries.forEach { segment ->
            val mark = marks[segment]
            val start = mark.start ?: mark.end ?: return@forEach
            val end = maxOf(mark.end ?: start, start)
            val x = size.width * (start * 1000f / durationMs).coerceIn(0f, 1f)
            val width = (size.width * (end * 1000f / durationMs).coerceIn(0f, 1f) - x).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = segment.color,
                topLeft = Offset(x, -6.dp.toPx()),
                size = Size(width, height),
                cornerRadius = CornerRadius(height / 2f)
            )
        }
    }

private class PlayerTimingPanelHost(
    private val viewModel: PlayerViewModel,
    private val scope: CoroutineScope,
    private val onSendResult: (SendRequest) -> Unit,
    private val onImported: () -> Unit
) : TimingPanelHost {
    private var seekJob: Job? = null

    override val bank: TimingBankUiState get() = viewModel.timingBank.uiState.value
    override val positionSeconds: Double get() = viewModel.playbackTimeline.value.currentPosition / 1000.0
    override val appIntervals: List<SkipInterval> get() = viewModel.controller.skipIntervals

    override fun mark(segment: TimingSegment, edge: TimingEdge, seconds: Double) =
        viewModel.timingBank.mark(segment, edge, seconds)

    override fun adjust(segment: TimingSegment, edge: TimingEdge, delta: Int) =
        viewModel.timingBank.adjust(segment, edge, delta)

    override fun setAbsent(segment: TimingSegment, absent: Boolean) = viewModel.timingBank.setAbsent(segment, absent)
    override fun clear() = viewModel.timingBank.clear()
    override fun copyPrevious() = viewModel.timingBank.copyPrevious()

    override fun send() {
        scope.launch {
            onSendResult(viewModel.timingBank.send(viewModel.playbackTimeline.value.duration / 1000.0))
        }
    }

    override fun seek(seconds: Int, delayMs: Long) {
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(delayMs)
            viewModel.controller.seekToMarkedTime(seconds)
        }
    }

    override fun onImportedFromApp() = onImported()
    override fun close() = viewModel.onEvent(PlayerEvent.OnDismissTimingPanel)
}

/** O painel guarda tambem o aviso curto que aparece no alto. */
internal class TimingPanelHolder(internal val controller: TimingPanelController, private val notice: () -> String?) {
    val noticeText: String? get() = notice()
    fun onKey(keyCode: Int, repeatCount: Int) = controller.onKey(keyCode, repeatCount)
    fun onBack(): Boolean = controller.onBack()
    fun reset() = controller.reset()
}

@Composable
internal fun rememberTimingPanelController(viewModel: PlayerViewModel): TimingPanelHolder {
    val scope = rememberCoroutineScope()
    var notice by remember { mutableStateOf<String?>(null) }
    val requestTexts = mapOf(
        SendRequest.QUEUED to stringResource(R.string.timing_bank_sending_notice),
        SendRequest.NO_LINK to stringResource(R.string.timing_bank_no_link),
        SendRequest.NOTHING_MARKED to stringResource(R.string.timing_bank_nothing_marked),
        SendRequest.INVERTED to stringResource(R.string.timing_bank_inverted),
        SendRequest.UNKNOWN_EPISODE to stringResource(R.string.timing_bank_unknown_episode)
    )
    val outcomeTexts = mapOf(
        SendOutcome.SENT to stringResource(R.string.timing_bank_sent_notice),
        SendOutcome.QUEUED_ONE_SENT to stringResource(R.string.timing_bank_queue_sent_notice),
        SendOutcome.FAILED to stringResource(R.string.timing_bank_failed_notice)
    )
    val importedText = stringResource(R.string.timing_bank_imported_notice)
    val latestRequestTexts by rememberUpdatedState(requestTexts)
    val latestOutcomeTexts by rememberUpdatedState(outcomeTexts)
    val latestImportedText by rememberUpdatedState(importedText)

    LaunchedEffect(viewModel) {
        viewModel.timingBank.outcomes.collect { notice = latestOutcomeTexts[it] }
    }
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        // "Enviando" espera a resposta; os outros saem sozinhos.
        delay(if (notice == latestRequestTexts[SendRequest.QUEUED]) 30_000L else NOTICE_MS)
        notice = null
    }
    return remember(viewModel) {
        TimingPanelHolder(
            controller = TimingPanelController(
                PlayerTimingPanelHost(
                    viewModel = viewModel,
                    scope = scope,
                    onSendResult = { result ->
                        notice = latestRequestTexts[result]
                        if (result == SendRequest.QUEUED) viewModel.onEvent(PlayerEvent.OnDismissTimingPanel)
                    },
                    onImported = { notice = latestImportedText }
                )
            ),
            notice = { notice }
        )
    }
}

/** Troca de episodio, abertura do painel e o atalho que nasce na pausa. */
@Composable
internal fun TimingBankEffects(
    viewModel: PlayerViewModel,
    uiState: PlayerUiState,
    panel: TimingPanelHolder,
    onShortcutVisibleChanged: (Boolean) -> Unit
) {
    LaunchedEffect(uiState.currentSeason, uiState.currentEpisode, uiState.currentVideoId) {
        viewModel.controller.openTimingBankEpisode()
    }
    LaunchedEffect(uiState.showTimingPanel) {
        if (uiState.showTimingPanel) {
            onShortcutVisibleChanged(false)
            panel.reset()
        }
    }
    var hasPlayed by remember(uiState.currentVideoId) { mutableStateOf(false) }
    val paused = !uiState.isPlaying && !uiState.isBuffering && !uiState.showLoadingOverlay &&
        !uiState.playbackEnded && uiState.error == null
    LaunchedEffect(uiState.isPlaying) { if (uiState.isPlaying) hasPlayed = true }
    LaunchedEffect(paused) {
        val offer = paused && hasPlayed && !uiState.showTimingPanel &&
            viewModel.controller.canMarkTimings && viewModel.timingBank.uiState.value.hasLink &&
            viewModel.playbackTimeline.value.currentPosition < SHORTCUT_UNTIL_MS
        onShortcutVisibleChanged(offer)
    }
}

@Composable
internal fun TimingBankOverlays(
    viewModel: PlayerViewModel,
    panel: TimingPanelHolder,
    panelVisible: Boolean,
    shortcutVisible: Boolean,
    shortcutModifier: Modifier,
    panelModifier: Modifier,
    noticeModifier: Modifier,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = shortcutVisible && !panelVisible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = shortcutModifier.then(modifier)
    ) {
        if (LocalNovoLayout.current) {
            // Sempre aceso: com ele na tela, o OK abre o painel.
            NovoPlayerPrompt(R.raw.novo_ic_timer, stringResource(R.string.timing_bank_mark_title), focused = true)
        } else Row(
            modifier = Modifier
                .clip(novoOr(NovoTokens.playerShape, RoundedCornerShape(16.dp)))
                .background(Color.White)
                .padding(start = 11.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Timer, contentDescription = null, tint = InkText, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.timing_bank_mark_title),
                color = InkText,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }

    AnimatedVisibility(
        visible = panelVisible,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(120)),
        modifier = panelModifier.then(modifier)
    ) {
        val bank by viewModel.timingBank.uiState.collectAsState()
        val timeline by viewModel.playbackTimeline.collectAsState()
        TimingMarkPanel(
            panel = panel.controller,
            bank = bank,
            positionMs = timeline.currentPosition,
            durationMs = timeline.duration
        )
    }

    val notice = panel.noticeText
    var lastNotice by remember { mutableStateOf("") }
    if (notice != null) lastNotice = notice
    AnimatedVisibility(
        visible = notice != null,
        enter = fadeIn(tween(150)),
        exit = fadeOut(tween(200)),
        modifier = noticeModifier.then(modifier)
    ) {
        Text(
            text = lastNotice,
            color = PanelText,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(novoOr(NovoTokens.playerPanelShape, RoundedCornerShape(18.dp)))
                .background(Color.Black.copy(alpha = 0.88f))
                .padding(horizontal = 16.dp, vertical = 9.dp)
        )
    }
}

@Composable
internal fun TimingMarkPanel(
    panel: TimingPanelController,
    bank: TimingBankUiState,
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier
) {
    val shape = novoOr(NovoTokens.playerPanelShape, RoundedCornerShape(16.dp))
    val line = Color.White.copy(alpha = 0.10f)
    Column(
        modifier = modifier
            .width(500.dp)
            .clip(shape)
            .background(Color.Black.copy(alpha = 0.90f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.timing_bank_mark_title),
                color = PanelText,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Text(text = formatTime(positionMs), color = PanelText.copy(alpha = 0.7f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(14.dp))
        TimingPanelBar(bank.marks, positionMs, durationMs)
        Spacer(Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(NAME_WEIGHT))
            ColumnTitle(stringResource(R.string.timing_bank_start), TIME_WEIGHT)
            ColumnTitle(stringResource(R.string.timing_bank_end), TIME_WEIGHT)
            ColumnTitle(stringResource(R.string.timing_bank_absent), ABSENT_WEIGHT)
        }
        TimingSegment.entries.forEach { segment ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(line))
            SegmentRow(segment, panel, bank, line)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            panel.actions.forEachIndexed { index, action ->
                ActionPill(
                    text = stringResource(action.label),
                    focused = panel.row == TimingPanelController.ACTIONS_ROW && panel.column == index
                )
            }
            Text(
                text = statusText(bank),
                color = PanelText.copy(alpha = 0.55f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(
                when {
                    panel.adjusting -> R.string.timing_bank_hint_adjust
                    panel.row == TimingPanelController.ACTIONS_ROW -> R.string.timing_bank_hint_confirm
                    else -> R.string.timing_bank_hint_mark
                }
            ),
            color = PanelText.copy(alpha = 0.5f),
            fontSize = 10.sp,
            modifier = Modifier.align(Alignment.End)
        )
    }
}

private const val NAME_WEIGHT = 0.31f
private const val TIME_WEIGHT = 0.24f
private const val ABSENT_WEIGHT = 0.21f

@Composable
private fun TimingPanelBar(marks: TimingMarks, positionMs: Long, durationMs: Long) {
    val fraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .timingRanges(marks, durationMs)
            .height(3.dp)
            .background(Color.White.copy(alpha = 0.28f))
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(novoOr(NovoTokens.accent, Color.White)))
    }
}

@Composable
private fun RowScope.ColumnTitle(text: String, weight: Float) {
    Text(
        text = text.uppercase(),
        color = PanelText.copy(alpha = 0.6f),
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.weight(weight)
    )
}

@Composable
private fun SegmentRow(segment: TimingSegment, panel: TimingPanelController, bank: TimingBankUiState, line: Color) {
    val mark = bank.marks[segment]
    val rowFocused = panel.row == segment.ordinal
    Row(modifier = Modifier.fillMaxWidth().height(37.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(modifier = Modifier.weight(NAME_WEIGHT), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(5.dp).clip(CircleShape)
                    .background(segment.color.copy(alpha = if (mark.absent) 0.4f else 1f))
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = stringResource(segment.label),
                    color = PanelText.copy(alpha = if (mark.absent) 0.47f else 1f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                bank.fixedSeconds[segment]?.let {
                    Text(
                        text = stringResource(R.string.timing_bank_fixed, formatTime(it * 1000L)),
                        color = PanelText.copy(alpha = 0.5f),
                        fontSize = 9.sp,
                        maxLines = 1
                    )
                }
            }
        }
        TimingEdge.entries.forEach { edge ->
            val focused = rowFocused && panel.column == edge.ordinal
            Separator(line)
            Cell(focused, Modifier.weight(TIME_WEIGHT)) {
                val time = mark.time(edge)?.let { formatTime(it * 1000L) } ?: "--:--"
                Text(
                    text = if (focused && panel.adjusting) "\u2039  $time  \u203A" else time,
                    color = when {
                        mark.isInverted -> if (focused) Color(0xFF9A6200) else WarningText
                        focused -> InkText
                        mark.absent || mark.time(edge) == null -> PanelText.copy(alpha = 0.4f)
                        else -> PanelText
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
        val absentFocused = rowFocused && panel.column == TimingPanelController.ABSENT_COLUMN
        Separator(line)
        Cell(absentFocused, Modifier.weight(ABSENT_WEIGHT)) {
            val tint = if (absentFocused) InkText else PanelText
            Box(
                modifier = Modifier
                    .size(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .then(
                        if (mark.absent) Modifier.background(tint)
                        else Modifier.border(1.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (mark.absent) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = if (absentFocused) Color.White else InkText,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun Separator(color: Color) {
    Box(Modifier.width(1.dp).fillMaxHeight().background(color))
}

@Composable
private fun Cell(focused: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .fillMaxHeight()
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .clip(novoOr(NovoTokens.playerSmallShape, RoundedCornerShape(10.dp)))
            .background(if (focused) Color.White else Color.Transparent),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun ActionPill(text: String, focused: Boolean) {
    Text(
        text = text,
        color = if (focused) InkText else PanelText,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(novoOr(NovoTokens.playerShape, RoundedCornerShape(15.dp)))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 13.dp, vertical = 7.dp)
    )
}

private val TimingPanelAction.label: Int
    get() = when (this) {
        TimingPanelAction.SEND -> R.string.timing_bank_send
        TimingPanelAction.COPY_PREVIOUS -> R.string.timing_bank_copy_previous
        TimingPanelAction.FROM_APP -> R.string.timing_bank_from_app
        TimingPanelAction.CLEAR -> R.string.action_clear
    }

private val TimingSegment.label: Int
    get() = when (this) {
        TimingSegment.OPENING -> R.string.timing_bank_opening
        TimingSegment.RECAP -> R.string.timing_bank_recap
        TimingSegment.ENDING -> R.string.timing_bank_ending
    }

@Composable
private fun statusText(bank: TimingBankUiState): String = when {
    bank.sending -> stringResource(R.string.timing_bank_status_sending)
    bank.state == TimingState.SENT -> stringResource(R.string.timing_bank_status_sent)
    bank.state == TimingState.QUEUED -> stringResource(R.string.timing_bank_status_queued)
    bank.state == TimingState.NEW -> stringResource(R.string.timing_bank_status_new)
    else -> bank.episode?.let { "T${it.season} \u00B7 E${it.episode}" }.orEmpty()
}
