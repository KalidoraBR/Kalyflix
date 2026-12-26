package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.data.livetv.LiveOpenRequest
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.ui.screens.livetv.LiveChannelLogo
import com.nuvio.tv.ui.screens.livetv.rememberHourFormat
import com.nuvio.tv.ui.screens.livetv.rememberLiveNow
import com.nuvio.tv.ui.theme.NovoTokens
import kotlinx.coroutines.delay

private const val BANNER_MS = 4_000L
private const val ON_AIR_MS = 1_500L
private const val STALLED_MS = 15_000L

/** KALYFLIX: a faixa do canal por cima do video, a troca de canal e a lista rapida, a unica que recebe foco. */
@Composable
internal fun BoxScope.LiveChannelLayer(
    viewModel: PlayerViewModel,
    error: String?,
    loading: Boolean,
    waiting: Boolean,
    onAir: Boolean,
    controlsVisible: Boolean,
    onOpen: (LiveOpenRequest) -> Unit
) {
    val zap = viewModel.liveZap ?: return
    val ui by zap.ui.collectAsState()
    val epg by zap.epg.collectAsState()
    val latestOnOpen by rememberUpdatedState(onOpen)
    var visible by remember { mutableStateOf(true) }

    LaunchedEffect(zap) {
        zap.open.collect {
            viewModel.stopAndRelease()
            latestOnOpen(it)
        }
    }
    LaunchedEffect(error) {
        if (error != null) zap.recover()
    }
    LaunchedEffect(onAir, waiting, error) {
        if (error != null) return@LaunchedEffect
        if (onAir && !waiting) {
            delay(ON_AIR_MS)
            zap.onPlaying()
        } else if (waiting) {
            // Travado tempo demais: religa ou passa para a proxima fonte, enquanto houver.
            do delay(STALLED_MS) while (zap.recover())
        }
    }
    LaunchedEffect(ui.stamp, ui.status, loading) {
        visible = true
        if (ui.status == LiveZapStatus.SWITCHING || ui.status == LiveZapStatus.RECOVERING || loading) return@LaunchedEffect
        delay(BANNER_MS)
        visible = false
    }
    NovoFade(
        visible = visible && !controlsVisible && !zap.listOpen && (error == null || ui.status != LiveZapStatus.PLAYING),
        durationMs = 180,
        modifier = Modifier.align(Alignment.BottomCenter).zIndex(3.5f)
    ) {
        val shade = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))) }
        Box(Modifier.fillMaxWidth().height(170.dp).background(shade), contentAlignment = Alignment.BottomStart) {
            LiveChannelInfo(
                channel = ui.channel,
                number = ui.number,
                detail = when (ui.status) {
                    LiveZapStatus.PLAYING -> ui.channel.addonName
                    LiveZapStatus.SWITCHING -> stringResource(R.string.live_tv_switching)
                    LiveZapStatus.NO_SIGNAL -> stringResource(R.string.live_tv_no_signal_short)
                    LiveZapStatus.RECOVERING -> stringResource(R.string.live_tv_recovering)
                },
                live = ui.status == LiveZapStatus.PLAYING,
                epg = epg,
                modifier = Modifier.padding(start = NovoPlayerMarginStart, bottom = 34.dp)
            )
        }
    }
    if (zap.listOpen) {
        LiveQuickList(
            channels = zap.channels,
            playingKey = zap.playing.key,
            epg = epg,
            onPick = zap::pick,
            onClose = { zap.closeList() },
            modifier = Modifier.align(Alignment.CenterStart).zIndex(4f)
        )
    }
}

@Composable
private fun LiveChannelInfo(
    channel: LiveChannel,
    number: Int,
    detail: String,
    live: Boolean,
    epg: LiveEpg?,
    modifier: Modifier
) {
    val now = rememberLiveNow()
    val hour = rememberHourFormat()
    val schedule = remember(epg, channel) { epg?.schedule(channel) }
    val program = remember(schedule, now) { schedule?.at(now) }
    val next = remember(schedule, now) { schedule?.nextAfter(now) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(104.dp).height(58.dp).clip(NovoTokens.playerShape).background(Color(0xE6202020)),
            contentAlignment = Alignment.Center
        ) {
            LiveChannelLogo(channel, Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp))
        }
        Column(Modifier.padding(start = 16.dp).widthIn(max = 520.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                if (number > 0) {
                    Text(
                        number.toString(), color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp,
                        modifier = Modifier.padding(end = 9.dp, bottom = 2.dp)
                    )
                }
                Text(
                    channel.name, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (live) LiveBadge(Modifier.padding(end = 9.dp))
                Text(
                    if (live && program != null) program.title else detail,
                    color = Color.White.copy(alpha = if (live && program != null) 0.95f else 0.72f), fontSize = 12.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            if (live && program != null) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.width(90.dp).height(3.dp).clip(NovoTokens.playerSmallShape).background(Color.White.copy(alpha = 0.3f))
                    ) {
                        val progress = (now - program.startMs).toFloat() / (program.endMs - program.startMs)
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(3.dp).background(NovoTokens.accent))
                    }
                    Text(
                        listOfNotNull(
                            "${hour(program.startMs)} – ${hour(program.endMs)}",
                            next?.let { stringResource(R.string.live_tv_next, it.title) }
                        ).joinToString("  •  "),
                        color = Color.White.copy(alpha = 0.72f), fontSize = 11.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.clip(NovoTokens.playerSmallShape).background(NovoTokens.accent).padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(stringResource(R.string.live_tv_badge), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

/** Os controles de uma transmissao ao vivo: sem barra de tempo, so o canal e uma fileira de botoes. */
@Composable
internal fun NovoLiveControls(
    uiState: PlayerUiState,
    viewModel: PlayerViewModel,
    firstFocusRequester: FocusRequester,
    onPlayPause: () -> Unit,
    onShowAudioDialog: () -> Unit,
    onShowSubtitleDialog: () -> Unit,
    onToggleSubtitles: () -> Unit,
    onShowSourcesPanel: () -> Unit,
    onToggleAspectRatio: () -> Unit,
    onResetHideTimer: () -> Unit,
    onControlsClearanceChanged: (Float) -> Unit
) {
    val zap = viewModel.liveZap
    val playing = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent
    val shade = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(232.dp).background(shade))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .onGloballyPositioned { coordinates ->
                    val rootHeight = coordinates.findRootCoordinates().size.height
                    if (rootHeight > 0) {
                        onControlsClearanceChanged((rootHeight - coordinates.boundsInRoot().top).coerceAtLeast(0f))
                    }
                }
                .padding(start = NovoPlayerMarginStart, end = NovoPlayerMarginEnd, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            if (zap != null) {
                val epg by zap.epg.collectAsState()
                LiveChannelInfo(zap.playing, zap.number, zap.playing.addonName, live = true, epg = epg, modifier = Modifier)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveBadge(Modifier.padding(end = 10.dp))
                    Text(
                        uiState.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NovoPill(
                    text = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                    onClick = onPlayPause,
                    onFocused = onResetHideTimer,
                    modifier = Modifier.focusRequester(firstFocusRequester)
                )
                if (zap != null) {
                    NovoPill(
                        text = stringResource(R.string.live_tv_channels_title),
                        onClick = {
                            viewModel.hideControls()
                            zap.openList()
                        },
                        onFocused = onResetHideTimer
                    )
                }
                NovoPill(
                    text = stringResource(R.string.novo_player_audio, selectedAudioName(uiState)),
                    onClick = onShowAudioDialog,
                    onFocused = onResetHideTimer
                )
                if (uiState.subtitleTracks.isNotEmpty()) {
                    NovoPill(
                        text = stringResource(R.string.novo_player_subtitles, selectedSubtitleName(uiState)),
                        onClick = onShowSubtitleDialog,
                        onLongClick = onToggleSubtitles,
                        onFocused = onResetHideTimer
                    )
                }
                NovoPill(stringResource(R.string.cd_sources), onShowSourcesPanel, onResetHideTimer)
                NovoPill(stringResource(R.string.cd_aspect_ratio), onToggleAspectRatio, onResetHideTimer)
                if (zap != null) {
                    val favorite by zap.favorite.collectAsState()
                    NovoPill(
                        stringResource(if (favorite) R.string.live_tv_unfavorite else R.string.live_tv_favorite),
                        zap::toggleFavorite, onResetHideTimer
                    )
                }
            }
        }
    }
}
