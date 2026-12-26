package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.ui.screens.livetv.LiveChannelLogo
import com.nuvio.tv.ui.screens.livetv.rememberLiveNow
import com.nuvio.tv.ui.theme.NovoTokens
import kotlinx.coroutines.delay

/** KALYFLIX: a lista de canais por cima do video, com o que esta passando em cada um. */
@Composable
internal fun LiveQuickList(
    channels: List<LiveChannel>,
    playingKey: String,
    epg: LiveEpg?,
    onPick: (LiveChannel) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier
) {
    val start = remember { channels.indexOfFirst { it.key == playingKey }.coerceAtLeast(0) }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (start - 3).coerceAtLeast(0))
    val requester = remember { FocusRequester() }
    var focusedIndex by remember { mutableIntStateOf(-1) }
    val now = rememberLiveNow()
    LaunchedEffect(Unit) {
        // Esconder os controles devolve o foco ao video alguns quadros depois; a lista fica com ele.
        repeat(6) {
            withFrameNanos { }
            if (focusedIndex < 0) runCatching { requester.requestFocus() }
            delay(60)
        }
    }
    Column(
        modifier
            .padding(16.dp)
            .width(330.dp)
            .fillMaxHeight()
            .clip(NovoTokens.playerPanelShape)
            .background(Color(0xF2101010))
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) onClose()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> true
                    KeyEvent.KEYCODE_DPAD_UP -> focusedIndex <= 0
                    KeyEvent.KEYCODE_DPAD_DOWN -> focusedIndex >= channels.lastIndex
                    else -> false
                }
            }
    ) {
        Text(
            stringResource(R.string.live_tv_channels_title), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 10.dp)
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            itemsIndexed(channels, key = { _, it -> it.key }) { index, channel ->
                val schedule = remember(epg, channel) { epg?.schedule(channel) }
                QuickRow(
                    channel = channel,
                    number = index + 1,
                    program = remember(schedule, now) { schedule?.at(now)?.title },
                    playing = channel.key == playingKey,
                    onFocusChanged = { if (it) focusedIndex = index else if (focusedIndex == index) focusedIndex = -1 },
                    onClick = { onPick(channel) },
                    modifier = if (index == start) Modifier.focusRequester(requester) else Modifier
                )
            }
        }
    }
}

@Composable
private fun QuickRow(
    channel: LiveChannel,
    number: Int,
    program: String?,
    playing: Boolean,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(50.dp)
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    onFocusChanged(it.isFocused)
                }
            }
            .clip(NovoTokens.playerShape)
            .background(if (focused) NovoTokens.focus else Color.Transparent)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(number.toString(), color = NovoTokens.contentSecondary(focused), fontSize = 11.sp, maxLines = 1, modifier = Modifier.width(30.dp))
        Box(
            Modifier.width(54.dp).height(34.dp).clip(NovoTokens.playerSmallShape).background(Color(0xFF202020)),
            contentAlignment = Alignment.Center
        ) {
            LiveChannelLogo(channel, Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 4.dp), nameSize = 7.5.sp)
        }
        Column(Modifier.weight(1f).padding(start = 11.dp)) {
            Text(
                channel.name, color = NovoTokens.content(focused), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (program != null) {
                Text(
                    program, color = NovoTokens.contentSecondary(focused), fontSize = 10.5.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (playing) {
            Box(Modifier.padding(start = 8.dp).width(7.dp).height(7.dp).clip(NovoTokens.playerSmallShape).background(NovoTokens.accent))
        }
    }
}
