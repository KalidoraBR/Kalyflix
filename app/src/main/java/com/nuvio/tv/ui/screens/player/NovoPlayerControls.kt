package com.nuvio.tv.ui.screens.player

import android.text.format.DateFormat
import androidx.annotation.RawRes
import com.nuvio.tv.ui.util.preloadRawSvg
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import android.view.KeyEvent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import androidx.tv.material3.LocalTextStyle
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

// KALYFLIX: os controles do player no layout Novo. Proporcoes do Legacy (tela de 1920x1080, dividida por 2) com 10% a mais:
// no tamanho exato pareceu pequeno na TV, e com 20% pareceu grande e com a barra alta demais.
internal val NovoPlayerMarginStart = 42.dp
internal val NovoPlayerMarginEnd = 50.dp

/** Onde o "Pular abertura" pousa: logo em cima da barra. */
internal val NovoPlayerSkipBottom = 122.dp

private val BottomMargin = 28.dp
private val PlaySize = 56.dp
private val PlayIconSize = 24.dp
private val TopIconSize = 36.dp
private val TopIconStep = 47.dp
private val PillHeight = 31.dp

/** O circulo do play desce ao lado das pilulas, como no Legacy: a barra fica a 78 do fundo da tela. */
private val TransportBottom = 50.dp

private class NovoAction(
    @param:RawRes val icon: Int,
    val label: String,
    val onClick: () -> Unit,
    val focusRequester: FocusRequester? = null,
    val tint: Color = Color.White
)

@Composable
internal fun NovoPlayerControls(
    uiState: PlayerUiState,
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
    val topFocusRequester = remember { FocusRequester() }
    val pillsFocusRequester = remember { FocusRequester() }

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
                rowFocusRequesters = listOf(topFocusRequester, aboveBarFocusRequester),
                downFocusRequester = barFocusRequester,
                onUp = onHideControls,
                onFocused = onResetHideTimer,
                modifier = Modifier.align(Alignment.TopStart).padding(start = NovoPlayerMarginStart, top = 26.dp)
            )
            // Com o "Mais" aberto os icones ocupam a linha inteira.
            if (!uiState.showMoreDialog) {
                NovoHeader(
                    uiState = uiState,
                    viewModel = viewModel,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 29.dp, end = NovoPlayerMarginEnd)
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onGloballyPositioned { coordinates ->
                        val rootHeight = coordinates.findRootCoordinates().size.height
                        if (rootHeight > 0) {
                            onControlsClearanceChanged((rootHeight - coordinates.boundsInRoot().top).coerceAtLeast(0f))
                        }
                    }
            ) {
                NovoTransportRow(
                    uiState = uiState,
                    viewModel = viewModel,
                    timingMarks = timingBankState.marks,
                    playFocusRequester = playFocusRequester,
                    barFocusRequester = barFocusRequester,
                    barUpFocusRequester = barUpFocusRequester ?: topFocusRequester,
                    pillsFocusRequester = pillsFocusRequester,
                    onPlayPause = onPlayPause,
                    onFocused = onResetHideTimer,
                    modifier = Modifier.padding(
                        start = NovoPlayerMarginStart,
                        end = NovoPlayerMarginEnd,
                        bottom = TransportBottom
                    )
                )
                Box(modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = BottomMargin)) {
                    NovoPills(
                        uiState = uiState,
                        focusRequester = pillsFocusRequester,
                        upFocusRequester = barFocusRequester,
                        onShowAudioDialog = onShowAudioDialog,
                        onShowSubtitleDialog = onShowSubtitleDialog,
                        onToggleSubtitles = onToggleSubtitles,
                        onShowTimingPanel = onShowTimingPanel,
                        onShowChaptersPanel = onShowChaptersPanel.takeIf { uiState.chapters.isNotEmpty() },
                        onDown = onHideControls,
                        onFocused = onResetHideTimer
                    )
                }
            }
        }
    }
}

/** Os icones dos controles ficam prontos enquanto o video carrega. */
@Composable
internal fun NovoPlayerIconsReady() {
    val context = LocalContext.current
    val density = LocalDensity.current
    LaunchedEffect(density) {
        val top = with(density) { (TopIconSize * 0.58f).roundToPx() }
        val play = with(density) { PlayIconSize.roundToPx() }
        preloadRawSvg(context, listOf(R.raw.novo_ic_pause_fill, R.raw.novo_ic_play_fill), play)
        preloadRawSvg(
            context,
            listOf(
                R.raw.novo_ic_arrow_left, R.raw.novo_ic_rotate_ccw, R.raw.novo_ic_skip_forward,
                R.raw.novo_ic_list_video, R.raw.novo_ic_layers, R.raw.novo_ic_ellipsis, R.raw.novo_ic_disc,
                R.raw.novo_ic_users, R.raw.novo_ic_gauge, R.raw.novo_ic_ratio, R.raw.novo_ic_swap,
                R.raw.novo_ic_external_link, R.raw.novo_ic_info, R.raw.novo_ic_flag
            ),
            top
        )
    }
}

@Composable
private fun BoxScope.NovoShades() {
    val top = remember { Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)) }
    val bottom = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))) }
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(180.dp).background(top))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(232.dp).background(bottom))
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
        icon = R.raw.novo_ic_ellipsis,
        label = stringResource(if (uiState.showMoreDialog) R.string.cd_close_more_actions else R.string.novo_player_more),
        onClick = onToggleMoreActions
    )
    val back = NovoAction(R.raw.novo_ic_arrow_left, stringResource(R.string.cd_back), onBack)
    val restart = NovoAction(R.raw.novo_ic_rotate_ccw, stringResource(R.string.novo_player_restart), onRestart)
    val next = NovoAction(R.raw.novo_ic_skip_forward, stringResource(R.string.novo_player_next), onPlayNextEpisode)
    val episodes = NovoAction(
        R.raw.novo_ic_list_video, stringResource(R.string.cd_episodes), onShowEpisodesPanel
    )
    val sources = NovoAction(R.raw.novo_ic_layers, stringResource(R.string.cd_sources), onShowSourcesPanel)
    val discTitles = NovoAction(R.raw.novo_ic_disc, stringResource(R.string.player_disc_titles), onShowDiscTitles)
    val party = NovoAction(
        icon = R.raw.novo_ic_users,
        label = stringResource(R.string.party_title),
        onClick = { onShowPartyPanel?.invoke() },
        tint = if (partyActive) NovoTokens.accent else Color.White
    )
    val speed = NovoAction(R.raw.novo_ic_gauge, stringResource(R.string.cd_playback_speed), onShowSpeedDialog)
    val aspect = NovoAction(R.raw.novo_ic_ratio, stringResource(R.string.cd_aspect_ratio), onToggleAspectRatio)
    val engine = NovoAction(
        R.raw.novo_ic_swap, stringResource(R.string.cd_switch_player_engine), onSwitchPlayerEngine
    )
    val external = NovoAction(
        icon = R.raw.novo_ic_external_link,
        label = stringResource(R.string.cd_open_external_player),
        onClick = { onOpenInExternalPlayer?.invoke() }
    )
    val info = NovoAction(
        R.raw.novo_ic_info, stringResource(R.string.cd_stream_info), onShowStreamInfo, streamInfoFocusRequester
    )
    val report = NovoAction(
        R.raw.novo_ic_flag, stringResource(R.string.player_report_issue), onReportPlaybackIssue
    )
    return buildList {
        add(back)
        add(restart)
        if (nextReady) add(next)
        if (hasEpisode) add(episodes)
        add(sources)
        add(more)
        if (uiState.showMoreDialog) {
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

/** Icone solto; no foco vira um disco branco com o nome embaixo, em maiusculas. */
@Composable
private fun NovoIconButton(
    @RawRes icon: Int,
    label: String,
    size: Dp,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White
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
                .background(if (focused) NovoTokens.focus else Color.Transparent)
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
                painter = rememberRawSvgPainter(icon, size * 0.58f),
                contentDescription = null,
                tint = if (focused) NovoTokens.ink else tint,
                modifier = Modifier.size(size * 0.58f)
            )
        }
        if (focused) {
            // Fora da medida do botao: o nome nao empurra os vizinhos.
            Text(
                text = label.uppercase(),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .matchParentSize()
                    .wrapContentSize(Alignment.Center, unbounded = true)
                    .offset(y = size / 2 + 11.dp)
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
            fontSize = 20.sp,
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
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
        } else if (!uiState.releaseYear.isNullOrBlank()) {
            Text(
                text = uiState.releaseYear,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.5.sp,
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
        clock + "  \u2022  " + stringResource(R.string.player_ends_at, formatter.format(Date(now + remaining.toLong())))
    } else {
        clock
    }
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.66f),
        fontSize = 11.5.sp,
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
    barUpFocusRequester: FocusRequester,
    pillsFocusRequester: FocusRequester,
    onPlayPause: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    var barFocused by remember { mutableStateOf(false) }
    val playing = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent

    Row(
        modifier = modifier.fillMaxWidth().height(PlaySize),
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
                painter = rememberRawSvgPainter(
                    if (playing) R.raw.novo_ic_pause_fill else R.raw.novo_ic_play_fill, PlayIconSize
                ),
                contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                tint = if (barFocused) NovoTokens.ink else Color.White,
                modifier = Modifier.size(PlayIconSize)
            )
        }
        Spacer(Modifier.width(14.dp))
        NovoTime(timeline.currentPosition, timeline.duration)
        Spacer(Modifier.width(14.dp))
        NovoSeekBar(
            position = timeline.currentPosition,
            duration = timeline.duration,
            buffered = timeline.bufferedPosition,
            chapters = uiState.chapters,
            timingMarks = timingMarks,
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
        NovoTime((timeline.duration - timeline.currentPosition).coerceAtLeast(0L), timeline.duration)
    }
}

/** O escuro atras da barra quando so ela aparece. */
@Composable
internal fun NovoSeekShade(modifier: Modifier = Modifier) {
    val brush = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))) }
    Box(modifier.fillMaxWidth().height(232.dp).background(brush))
}

/**
 * Avancar ou voltar com os controles escondidos: so a pausa, os tempos e a barra, no mesmo lugar em
 * que ficam nos controles. Nada aqui recebe foco.
 */
@Composable
internal fun NovoSeekOverlay(viewModel: PlayerViewModel, uiState: PlayerUiState, timingMarks: TimingMarks) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    val playing = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = NovoPlayerMarginStart,
                    end = NovoPlayerMarginEnd,
                    bottom = TransportBottom
                )
                .height(PlaySize),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(PlaySize).clip(CircleShape).background(NovoTokens.focus),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = rememberRawSvgPainter(
                        if (playing) R.raw.novo_ic_pause_fill else R.raw.novo_ic_play_fill, PlayIconSize
                    ),
                    contentDescription = null,
                    tint = NovoTokens.ink,
                    modifier = Modifier.size(PlayIconSize)
                )
            }
            Spacer(Modifier.width(14.dp))
            NovoTime(timeline.currentPosition, timeline.duration)
            Spacer(Modifier.width(14.dp))
            NovoSeekBar(
                position = timeline.currentPosition,
                duration = timeline.duration,
                buffered = timeline.bufferedPosition,
                chapters = uiState.chapters,
                timingMarks = timingMarks,
                scrubbing = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(14.dp))
            NovoTime((timeline.duration - timeline.currentPosition).coerceAtLeast(0L), timeline.duration)
        }
    }
}

/** Largura fixa: a barra nao muda de tamanho quando os numeros mudam. */
@Composable
private fun NovoTime(value: Long, duration: Long) {
    Text(
        text = formatTime(value),
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        textAlign = TextAlign.End,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.widthIn(min = if (duration >= 3_600_000L) 56.dp else 42.dp)
    )
}

@Composable
private fun NovoSeekBar(
    position: Long,
    duration: Long,
    buffered: Long,
    chapters: List<PlayerChapter>,
    timingMarks: TimingMarks,
    scrubbing: Boolean,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.cd_seek_bar)
    fun fraction(value: Long) = if (duration > 0L) (value.toFloat() / duration).coerceIn(0f, 1f) else 0f
    // So desliza enquanto a pessoa procura: tocando, cada passo anda menos que um ponto da tela e a
    // animacao redesenhava os controles sem ninguem ver.
    val played by animateFloatAsState(
        fraction(position), if (scrubbing) tween(100) else snap(), label = "novoPlayed"
    )
    val loaded = fraction(buffered)
    val thickness by animateDpAsState(if (scrubbing) 6.dp else 4.dp, tween(120), label = "novoBarHeight")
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
    onShowChaptersPanel: (() -> Unit)?,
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
        if (onShowChaptersPanel != null) {
            NovoPill(
                text = stringResource(R.string.player_chapters),
                onClick = onShowChaptersPanel,
                onFocused = onFocused,
                modifier = keys
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun NovoPill(
    text: String,
    onClick: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .height(PillHeight)
            .widthIn(max = 260.dp)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clip(RoundedCornerShape(PillHeight / 2))
            .background(if (focused) NovoTokens.focus else NovoTokens.pill)
            .combinedClickableNoIndication(onClick, onLongClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (focused) NovoTokens.ink else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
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

/**
 * O formato do video na tela de pausa: as insignias em tons de cinza, no mesmo tamanho; sem
 * insignias, o que o player sabe do arquivo em texto.
 */
@Composable
internal fun NovoTechnicalRow(badges: List<StreamBadge>, uiState: PlayerUiState, modifier: Modifier = Modifier) {
    if (badges.isNotEmpty()) {
        PlayerBadges(badges = badges, modifier = modifier, monochrome = true)
        return
    }
    val audio = uiState.selectedAudioTrack()
    val labels = listOfNotNull(
        "HDR".takeIf { uiState.isHdrVideo },
        audio?.codec?.takeIf { it.isNotBlank() },
        when (val channels = audio?.channelCount) {
            null, 0 -> null
            1 -> "1.0"
            2 -> "2.0"
            6 -> "5.1"
            8 -> "7.1"
            else -> "$channels ch"
        }
    )
    if (labels.isEmpty()) return
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (label in labels) {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier
                    .border(1.dp, Color.White.copy(alpha = 0.40f), NovoTokens.shape)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

private fun PlayerUiState.selectedAudioTrack(): TrackInfo? =
    audioTracks.firstOrNull { it.index == selectedAudioTrackIndex }

@Composable
internal fun selectedAudioName(uiState: PlayerUiState): String {
    val track = uiState.selectedAudioTrack() ?: return stringResource(R.string.novo_player_unknown)
    return languageDisplayName(track.language) ?: track.name.ifBlank { stringResource(R.string.novo_player_unknown) }
}

@Composable
internal fun selectedSubtitleName(uiState: PlayerUiState): String {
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
