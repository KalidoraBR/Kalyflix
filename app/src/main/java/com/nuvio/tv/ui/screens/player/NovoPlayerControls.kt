package com.nuvio.tv.ui.screens.player

import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.StreamBadge
import com.nuvio.tv.data.local.InternalPlayerEngine
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.data.timingbank.TimingMarks
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale

// KALYFLIX: os controles do player no layout Novo. Medidas do Legacy (tela de 1920x1080) divididas por 2.
internal val NovoPlayerMarginStart = 42.dp
internal val NovoPlayerMarginEnd = 50.dp

/** Onde o "Pular abertura" pousa: logo em cima da barra. */
internal val NovoPlayerSkipBottom = 150.dp

private val BottomMargin = 44.dp
private val PlaySize = 52.dp
private val ChapterButtonSize = 32.dp
private val TopIconSize = 32.dp
private val TopIconStep = 43.dp

private class NovoAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val focusRequester: FocusRequester? = null,
    val tint: Color = Color.White
)

@Composable
internal fun NovoPlayerControls(
    uiState: PlayerUiState,
    playerBadges: List<StreamBadge>,
    viewModel: PlayerViewModel,
    timingBankState: TimingBankUiState,
    playFocusRequester: FocusRequester,
    barFocusRequester: FocusRequester,
    aboveBarFocusRequester: FocusRequester,
    streamInfoFocusRequester: FocusRequester,
    barUpFocusRequester: FocusRequester?,
    onPlayPause: () -> Unit,
    onPlayNextEpisode: () -> Unit,
    onRestart: () -> Unit,
    onSkipChapter: (Boolean) -> Unit,
    onShowChaptersPanel: () -> Unit,
    onShowEpisodesPanel: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onShowPartyPanel: (() -> Unit)?,
    partyActive: Boolean,
    onShowAudioDialog: () -> Unit,
    onShowSubtitleDialog: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onShowTimingPanel: (() -> Unit)?,
    onShowSpeedDialog: () -> Unit,
    onShowDiscTitles: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onSwitchPlayerEngine: () -> Unit,
    onReportPlaybackIssue: () -> Unit,
    onToggleMoreActions: () -> Unit,
    onOpenInExternalPlayer: (() -> Unit)?,
    onShowStreamInfo: () -> Unit,
    onResetHideTimer: () -> Unit,
    onHideControls: () -> Unit,
    onBack: () -> Unit,
    onControlsClearanceChanged: (Float) -> Unit
) {
    val hasChapters = uiState.chapters.isNotEmpty()
    val topFocusRequester = remember { FocusRequester() }
    val pillsFocusRequester = remember { FocusRequester() }
    // O que fica em cima da barra: os capitulos, quando ha, ou a fileira do topo.
    val firstAboveBar = if (hasChapters) aboveBarFocusRequester else topFocusRequester

    // Transporte sempre da esquerda para a direita, como nos outros layouts.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier = Modifier.fillMaxSize()) {
            NovoShades()
            NovoTopActions(
                actions = novoTopActions(
                    uiState = uiState,
                    streamInfoFocusRequester = streamInfoFocusRequester,
                    onBack = onBack,
                    onRestart = onRestart,
                    onPlayNextEpisode = onPlayNextEpisode,
                    onShowEpisodesPanel = onShowEpisodesPanel,
                    onShowSourcesPanel = onShowSourcesPanel,
                    onToggleMoreActions = onToggleMoreActions,
                    onShowChaptersPanel = onShowChaptersPanel,
                    onShowPartyPanel = onShowPartyPanel,
                    partyActive = partyActive,
                    onShowSpeedDialog = onShowSpeedDialog,
                    onShowDiscTitles = onShowDiscTitles,
                    onToggleAspectRatio = onToggleAspectRatio,
                    onSwitchPlayerEngine = onSwitchPlayerEngine,
                    onReportPlaybackIssue = onReportPlaybackIssue,
                    onOpenInExternalPlayer = onOpenInExternalPlayer,
                    onShowStreamInfo = onShowStreamInfo
                ),
                rowFocusRequesters = if (hasChapters) {
                    listOf(topFocusRequester)
                } else {
                    // Sem capitulos, quem sobe do "Pular" tambem cai aqui.
                    listOf(topFocusRequester, aboveBarFocusRequester)
                },
                downFocusRequester = firstAboveBar.takeIf { hasChapters } ?: barFocusRequester,
                onUp = onHideControls,
                onFocused = onResetHideTimer,
                modifier = Modifier.align(Alignment.TopStart).padding(start = NovoPlayerMarginStart, top = 30.dp)
            )
            NovoHeader(
                uiState = uiState,
                viewModel = viewModel,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 35.dp, end = NovoPlayerMarginEnd)
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onGloballyPositioned { coordinates ->
                        val rootHeight = coordinates.findRootCoordinates().size.height
                        if (rootHeight > 0) {
                            onControlsClearanceChanged((rootHeight - coordinates.boundsInRoot().top).coerceAtLeast(0f))
                        }
                    }
                    .padding(start = NovoPlayerMarginStart, end = NovoPlayerMarginEnd, bottom = BottomMargin)
            ) {
                NovoTransportRow(
                    uiState = uiState,
                    viewModel = viewModel,
                    timingMarks = timingBankState.marks,
                    playFocusRequester = playFocusRequester,
                    barFocusRequester = barFocusRequester,
                    chapterFocusRequester = aboveBarFocusRequester.takeIf { hasChapters },
                    barUpFocusRequester = barUpFocusRequester ?: firstAboveBar,
                    chapterUpFocusRequester = topFocusRequester,
                    pillsFocusRequester = pillsFocusRequester,
                    onPlayPause = onPlayPause,
                    onSkipChapter = onSkipChapter,
                    onFocused = onResetHideTimer
                )
                Spacer(Modifier.height(4.dp))
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    NovoTechnicalLabel(playerBadges, uiState, Modifier.align(Alignment.CenterEnd))
                    NovoPills(
                        uiState = uiState,
                        focusRequester = pillsFocusRequester,
                        upFocusRequester = barFocusRequester,
                        onShowAudioDialog = onShowAudioDialog,
                        onShowSubtitleDialog = onShowSubtitleDialog,
                        onToggleSubtitles = onToggleSubtitles,
                        onShowTimingPanel = onShowTimingPanel,
                        onDown = onHideControls,
                        onFocused = onResetHideTimer
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.NovoShades() {
    val top = remember { Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)) }
    val bottom = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))) }
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(150.dp).background(top))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(230.dp).background(bottom))
}

@Composable
private fun novoTopActions(
    uiState: PlayerUiState,
    streamInfoFocusRequester: FocusRequester,
    onBack: () -> Unit,
    onRestart: () -> Unit,
    onPlayNextEpisode: () -> Unit,
    onShowEpisodesPanel: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onToggleMoreActions: () -> Unit,
    onShowChaptersPanel: () -> Unit,
    onShowPartyPanel: (() -> Unit)?,
    partyActive: Boolean,
    onShowSpeedDialog: () -> Unit,
    onShowDiscTitles: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onSwitchPlayerEngine: () -> Unit,
    onReportPlaybackIssue: () -> Unit,
    onOpenInExternalPlayer: (() -> Unit)?,
    onShowStreamInfo: () -> Unit
): List<NovoAction> {
    val hasEpisode = uiState.currentSeason != null && uiState.currentEpisode != null
    val nextReady = uiState.nextEpisode?.hasAired == true &&
        (uiState.postPlayMode as? PostPlayMode.AutoPlay)?.let { !it.searching && it.countdownSec == null } != false
    val more = NovoAction(
        icon = Icons.Default.MoreHoriz,
        label = stringResource(if (uiState.showMoreDialog) R.string.cd_close_more_actions else R.string.novo_player_more),
        onClick = onToggleMoreActions
    )
    val back = NovoAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.cd_back), onBack)
    val restart = NovoAction(Icons.Default.Replay, stringResource(R.string.novo_player_restart), onRestart)
    val next = NovoAction(Icons.Default.SkipNext, stringResource(R.string.novo_player_next), onPlayNextEpisode)
    val episodes = NovoAction(
        Icons.AutoMirrored.Filled.List, stringResource(R.string.cd_episodes), onShowEpisodesPanel
    )
    val sources = NovoAction(Icons.Default.VideoLibrary, stringResource(R.string.cd_sources), onShowSourcesPanel)
    val chapters = NovoAction(
        Icons.AutoMirrored.Filled.Toc, stringResource(R.string.player_chapters), onShowChaptersPanel
    )
    val discTitles = NovoAction(Icons.Default.Album, stringResource(R.string.player_disc_titles), onShowDiscTitles)
    val party = NovoAction(
        icon = Icons.Rounded.Groups,
        label = stringResource(R.string.party_title),
        onClick = { onShowPartyPanel?.invoke() },
        tint = if (partyActive) NovoTokens.accent else Color.White
    )
    val speed = NovoAction(Icons.Default.Speed, stringResource(R.string.cd_playback_speed), onShowSpeedDialog)
    val aspect = NovoAction(Icons.Default.AspectRatio, stringResource(R.string.cd_aspect_ratio), onToggleAspectRatio)
    val engine = NovoAction(
        Icons.Default.SwapHoriz, stringResource(R.string.cd_switch_player_engine), onSwitchPlayerEngine
    )
    val external = NovoAction(
        icon = Icons.AutoMirrored.Filled.OpenInNew,
        label = stringResource(R.string.cd_open_external_player),
        onClick = { onOpenInExternalPlayer?.invoke() }
    )
    val info = NovoAction(
        Icons.Default.Info, stringResource(R.string.cd_stream_info), onShowStreamInfo, streamInfoFocusRequester
    )
    val report = NovoAction(
        Icons.Default.BugReport, stringResource(R.string.player_report_issue), onReportPlaybackIssue
    )
    return buildList {
        add(back)
        add(restart)
        if (nextReady) add(next)
        if (hasEpisode) add(episodes)
        add(sources)
        add(more)
        if (uiState.showMoreDialog) {
            if (uiState.chapters.isNotEmpty()) add(chapters)
            if (uiState.discTitles.size > 1 && uiState.internalPlayerEngine != InternalPlayerEngine.MVP_PLAYER) {
                add(discTitles)
            }
            if (onShowPartyPanel != null) add(party)
            add(speed)
            add(aspect)
            add(engine)
            if (onOpenInExternalPlayer != null) add(external)
            add(info)
            if (uiState.playbackIssueReportsEnabled &&
                uiState.playbackIssueReportStatus != PlaybackIssueReportStatus.Sending &&
                uiState.playbackIssueReportStatus != PlaybackIssueReportStatus.Sent
            ) {
                add(report)
            }
        }
    }
}

@Composable
private fun NovoTopActions(
    actions: List<NovoAction>,
    rowFocusRequesters: List<FocusRequester>,
    downFocusRequester: FocusRequester,
    onUp: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier) {
        actions.forEachIndexed { index, action ->
            Box(modifier = Modifier.width(TopIconStep), contentAlignment = Alignment.TopStart) {
                NovoIconButton(
                    icon = action.icon,
                    label = action.label,
                    size = TopIconSize,
                    tint = action.tint,
                    onClick = action.onClick,
                    labelBelow = true,
                    onFocused = onFocused,
                    modifier = Modifier
                        .then(if (index == 0) Modifier.focusRequesters(rowFocusRequesters) else Modifier)
                        .then(action.focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                        .verticalKeys(
                            onUp = onUp,
                            onDown = { runCatching { downFocusRequester.requestFocus() } }
                        )
                )
            }
        }
    }
}

private fun Modifier.focusRequesters(requesters: List<FocusRequester>): Modifier =
    requesters.fold(this) { modifier, requester -> modifier.focusRequester(requester) }

private fun Modifier.verticalKeys(onUp: () -> Unit, onDown: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val native = event.nativeKeyEvent
    if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
    when (native.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> onUp()
        KeyEvent.KEYCODE_DPAD_DOWN -> onDown()
        else -> return@onPreviewKeyEvent false
    }
    true
}

/** Icone solto; no foco vira um disco branco com o nome ao lado, em maiusculas. */
@Composable
private fun NovoIconButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    onClick: () -> Unit,
    labelBelow: Boolean,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    idleBackground: Color = Color.Transparent
) {
    var focused by remember { mutableStateOf(false) }
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = modifier
                .size(size)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .clip(CircleShape)
                .background(if (focused) NovoTokens.focus else idleBackground)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClick
                )
                .semantics {
                    contentDescription = label
                    role = Role.Button
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) NovoTokens.ink else tint,
                modifier = Modifier.size(size * 0.56f)
            )
        }
        if (focused) {
            // Fora da medida do botao: o nome nao empurra os vizinhos.
            Text(
                text = label.uppercase(),
                color = Color.White,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentSize(Alignment.Center, unbounded = true)
                    .offset(y = (size / 2 + 11.dp) * if (labelBelow) 1f else -1f)
            )
        }
    }
}

@Composable
private fun NovoHeader(uiState: PlayerUiState, viewModel: PlayerViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val season = uiState.currentSeason
    val episode = uiState.currentEpisode
    val isEpisode = season != null && episode != null
    Column(modifier = modifier.widthIn(max = 380.dp), horizontalAlignment = Alignment.End) {
        Text(
            text = if (isEpisode) uiState.contentName ?: uiState.title else uiState.title,
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (isEpisode) {
            val code = stringResource(R.string.season_episode_format, season!!, episode!!)
            val title = uiState.currentEpisodeTitle?.takeIf { it.isNotBlank() }?.localizeEpisodeTitle(context)
            Text(
                text = if (title != null) "$code  \u201C$title\u201D" else code,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
        } else if (!uiState.releaseYear.isNullOrBlank()) {
            Text(
                text = uiState.releaseYear,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        if (uiState.osdClockEnabled) NovoClock(viewModel, uiState.playbackSpeed)
    }
}

@Composable
private fun NovoClock(viewModel: PlayerViewModel, playbackSpeed: Float) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    val context = LocalContext.current
    val formatter = remember(context) { DateFormat.getTimeFormat(context) }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000L - value % 1_000L)
        }
    }
    val speed = playbackSpeed.takeIf { it > 0f } ?: 1f
    val clock = formatter.format(Date(now))
    val text = if (timeline.duration > 0L) {
        val remaining = (timeline.duration - timeline.currentPosition).coerceAtLeast(0L) / speed
        clock + "  \u00B7  " + stringResource(R.string.player_ends_at, formatter.format(Date(now + remaining.toLong())))
    } else {
        clock
    }
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.66f),
        fontSize = 10.5.sp,
        maxLines = 1,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun NovoTransportRow(
    uiState: PlayerUiState,
    viewModel: PlayerViewModel,
    timingMarks: TimingMarks,
    playFocusRequester: FocusRequester,
    barFocusRequester: FocusRequester,
    chapterFocusRequester: FocusRequester?,
    barUpFocusRequester: FocusRequester,
    chapterUpFocusRequester: FocusRequester,
    pillsFocusRequester: FocusRequester,
    onPlayPause: () -> Unit,
    onSkipChapter: (Boolean) -> Unit,
    onFocused: () -> Unit
) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    var barFocused by remember { mutableStateOf(false) }
    val playing = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent
    val toBar: () -> Unit = { runCatching { barFocusRequester.requestFocus() } }

    Row(
        modifier = Modifier.fillMaxWidth().height(PlaySize),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // O play acende com a barra: e ela que tem o foco e recebe o OK.
        Box(
            modifier = Modifier
                .size(PlaySize)
                .clip(CircleShape)
                .background(if (barFocused) NovoTokens.focus else NovoTokens.pill)
                .focusProperties { canFocus = false }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onPlayPause
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                tint = if (barFocused) NovoTokens.ink else Color.White,
                modifier = Modifier.size(28.dp)
            )
        }
        if (chapterFocusRequester != null) {
            Spacer(Modifier.width(10.dp))
            listOf(false, true).forEach { forward ->
                NovoIconButton(
                    icon = if (forward) Icons.Default.KeyboardDoubleArrowRight else Icons.Default.KeyboardDoubleArrowLeft,
                    label = stringResource(
                        if (forward) R.string.novo_player_next_chapter else R.string.novo_player_previous_chapter
                    ),
                    size = ChapterButtonSize,
                    idleBackground = NovoTokens.pill,
                    onClick = { onSkipChapter(forward) },
                    labelBelow = false,
                    onFocused = onFocused,
                    modifier = Modifier
                        .then(if (forward) Modifier.focusRequester(chapterFocusRequester) else Modifier)
                        .verticalKeys(
                            onUp = { runCatching { chapterUpFocusRequester.requestFocus() } },
                            onDown = toBar
                        )
                )
                if (!forward) Spacer(Modifier.width(10.dp))
            }
        }
        Spacer(Modifier.width(16.dp))
        NovoSeekBar(
            position = timeline.currentPosition,
            duration = timeline.duration,
            buffered = timeline.bufferedPosition,
            chapters = uiState.chapters,
            timingMarks = timingMarks,
            focused = barFocused,
            scrubbing = uiState.pendingPreviewSeekPosition != null,
            modifier = Modifier
                .weight(1f)
                .focusRequester(playFocusRequester)
                .focusRequester(barFocusRequester)
                .onFocusChanged {
                    barFocused = it.isFocused
                    if (it.isFocused) onFocused()
                }
                .focusable()
                .seekBarKeys(
                    onSeekPreview = { viewModel.onEvent(PlayerEvent.OnPreviewSeekBy(it)) },
                    onSeekCommit = { viewModel.onEvent(PlayerEvent.OnCommitPreviewSeek) },
                    upFocusRequester = barUpFocusRequester,
                    downFocusRequester = pillsFocusRequester,
                    onUpKey = null,
                    onClick = onPlayPause
                )
        )
        Spacer(Modifier.width(14.dp))
        val remaining = (timeline.duration - timeline.currentPosition).coerceAtLeast(0L)
        Text(
            text = buildString {
                append(formatTime(timeline.currentPosition))
                if (timeline.duration > 0L) append("  /  -").append(formatTime(remaining))
            },
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun NovoSeekBar(
    position: Long,
    duration: Long,
    buffered: Long,
    chapters: List<PlayerChapter>,
    timingMarks: TimingMarks,
    focused: Boolean,
    scrubbing: Boolean,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.cd_seek_bar)
    fun fraction(value: Long) = if (duration > 0L) (value.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val played by animateFloatAsState(fraction(position), tween(100), label = "novoPlayed")
    val loaded by animateFloatAsState(fraction(buffered), tween(200), label = "novoBuffered")
    val thickness by animateDpAsState(if (scrubbing) 5.5.dp else 3.5.dp, tween(120), label = "novoBarHeight")
    Box(
        modifier = modifier
            .height(PlaySize)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(fraction(position), 0f..1f)
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(thickness)
                .timingRanges(timingMarks, duration)
                .drawBehind {
                    val radius = CornerRadius(size.height / 2f)
                    drawRoundRect(Color.White.copy(alpha = 0.34f), cornerRadius = radius)
                    if (loaded > played) {
                        drawRoundRect(
                            Color.White.copy(alpha = 0.48f),
                            size = Size(size.width * loaded, size.height),
                            cornerRadius = radius
                        )
                    }
                    drawRoundRect(
                        NovoTokens.accent,
                        size = Size(size.width * played, size.height),
                        cornerRadius = radius
                    )
                    // Um risco branco onde cada capitulo comeca, passando um pouco da barra.
                    val tick = 1.5.dp.toPx()
                    val over = 2.5.dp.toPx()
                    if (duration > 0L) chapters.forEach { chapter ->
                        val at = chapter.startMs.toFloat() / duration
                        if (at <= 0f || at >= 1f) return@forEach
                        drawRect(
                            Color.White,
                            topLeft = Offset(size.width * at - tick / 2f, -over),
                            size = Size(tick, size.height + over * 2f)
                        )
                    }
                    if (focused) {
                        drawCircle(
                            NovoTokens.accent,
                            radius = if (scrubbing) 7.dp.toPx() else 5.dp.toPx(),
                            center = Offset(size.width * played, size.height / 2f)
                        )
                    }
                }
        )
    }
}

@Composable
private fun NovoPills(
    uiState: PlayerUiState,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    onShowAudioDialog: () -> Unit,
    onShowSubtitleDialog: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onShowTimingPanel: (() -> Unit)?,
    onDown: () -> Unit,
    onFocused: () -> Unit
) {
    val keys = Modifier.verticalKeys(
        onUp = { runCatching { upFocusRequester.requestFocus() } },
        onDown = onDown
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NovoPill(
            text = stringResource(R.string.novo_player_audio, selectedAudioName(uiState)),
            onClick = onShowAudioDialog,
            onFocused = onFocused,
            modifier = Modifier.focusRequester(focusRequester).then(keys)
        )
        NovoPill(
            text = stringResource(R.string.novo_player_subtitles, selectedSubtitleName(uiState)),
            onClick = onShowSubtitleDialog,
            onLongClick = onToggleSubtitles,
            onFocused = onFocused,
            modifier = keys
        )
        if (onShowTimingPanel != null) {
            NovoPill(
                text = stringResource(R.string.timing_bank_pill),
                onClick = onShowTimingPanel,
                onFocused = onFocused,
                modifier = keys
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NovoPill(
    text: String,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(29.dp)
            .widthIn(max = 230.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clip(RoundedCornerShape(15.dp))
            .background(if (focused) NovoTokens.focus else NovoTokens.pill)
            .combinedClickableNoIndication(onClick, onLongClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (focused) NovoTokens.ink else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@androidx.compose.foundation.ExperimentalFoundationApi
@Composable
private fun Modifier.combinedClickableNoIndication(onClick: () -> Unit, onLongClick: (() -> Unit)?): Modifier =
    this.then(
        Modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Button,
            onLongClick = onLongClick,
            onClick = onClick
        )
    )

@Composable
private fun NovoTechnicalLabel(badges: List<StreamBadge>, uiState: PlayerUiState, modifier: Modifier = Modifier) {
    if (badges.isNotEmpty()) {
        PlayerBadges(badges = badges, modifier = modifier.widthIn(max = 220.dp))
        return
    }
    val audio = uiState.selectedAudioTrack() ?: return
    val text = listOfNotNull(
        "HDR".takeIf { uiState.isHdrVideo },
        audio.codec?.takeIf { it.isNotBlank() },
        when (val channels = audio.channelCount) {
            null, 0 -> null
            1 -> "1.0"
            2 -> "2.0"
            6 -> "5.1"
            8 -> "7.1"
            else -> "$channels ch"
        }
    ).joinToString("  \u00B7  ")
    if (text.isEmpty()) return
    Text(
        text = text,
        color = NovoTokens.textSecondary,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.widthIn(max = 220.dp)
    )
}

private fun PlayerUiState.selectedAudioTrack(): TrackInfo? =
    audioTracks.firstOrNull { it.index == selectedAudioTrackIndex }

@Composable
private fun selectedAudioName(uiState: PlayerUiState): String {
    val track = uiState.selectedAudioTrack() ?: return stringResource(R.string.novo_player_unknown)
    return languageDisplayName(track.language) ?: track.name.ifBlank { stringResource(R.string.novo_player_unknown) }
}

@Composable
private fun selectedSubtitleName(uiState: PlayerUiState): String {
    uiState.selectedAddonSubtitle?.let { subtitle -> return languageDisplayName(subtitle.lang) ?: subtitle.lang }
    val track = uiState.subtitleTracks.firstOrNull { it.index == uiState.selectedSubtitleTrackIndex }
        ?: return stringResource(R.string.novo_player_subtitles_off)
    return languageDisplayName(track.language) ?: track.name.ifBlank { stringResource(R.string.novo_player_unknown) }
}

/** O nome do idioma na lingua do app; null quando a faixa nao diz qual e. */
internal fun languageDisplayName(code: String?, locale: Locale = Locale.getDefault()): String? {
    val normalized = code?.trim()?.replace('_', '-')?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    val language = when (normalized) {
        "und", "unk", "unknown", "none", "mul", "zxx" -> return null
        // Codigos de tres letras das legendas que o Java nao conhece.
        "pob", "pb" -> "pt-BR"
        "fre" -> "fr"
        "ger" -> "de"
        "chi" -> "zh"
        "dut" -> "nl"
        "gre" -> "el"
        "rum" -> "ro"
        "cze" -> "cs"
        else -> normalized
    }
    val tag = Locale.forLanguageTag(language)
    val name = tag.getDisplayName(locale)
    // Codigo que o aparelho nao conhece volta igual: melhor o nome da faixa.
    if (name.isBlank() || name.equals(language, ignoreCase = true)) return null
    return name.replaceFirstChar { it.titlecase(locale) }
}
