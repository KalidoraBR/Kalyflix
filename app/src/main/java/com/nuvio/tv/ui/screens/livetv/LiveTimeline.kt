package com.nuvio.tv.ui.screens.livetv

import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.EpgProgram
import com.nuvio.tv.domain.model.EpgSchedule
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import kotlinx.coroutines.delay
import java.util.Date

// KALYFLIX: a grade de horarios. Cada canal e uma linha com um foco so; esquerda e direita andam entre
// os programas dela, e o horario escolhido acompanha quem sobe ou desce.

private const val HALF_HOUR_MS = 30 * 60_000L
private const val WINDOW_MS = 4 * HALF_HOUR_MS
private const val MAX_AHEAD_MS = 24 * 3_600_000L
private val CHANNEL_WIDTH = 158.dp
private val ROW_HEIGHT = 50.dp

private fun floorHalfHour(timeMs: Long) = timeMs - Math.floorMod(timeMs, HALF_HOUR_MS)

/** A hora certa, renovada sozinha enquanto a tela esta aberta. */
@Composable
internal fun rememberLiveNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(20_000L)
            value = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
internal fun rememberHourFormat(): (Long) -> String {
    val context = LocalContext.current
    return remember(context) {
        val format = DateFormat.getTimeFormat(context);
        { time: Long -> format.format(Date(time)) }
    }
}

@Composable
internal fun LiveTimeline(
    state: LiveTvUiState,
    epg: LiveEpg?,
    listState: LazyListState,
    focusKey: String,
    requester: FocusRequester,
    selectedRequester: FocusRequester,
    onFocused: (LiveChannel) -> Unit,
    onOpen: (LiveChannel) -> Unit,
    onToggleFavorite: (LiveChannel) -> Unit
) {
    val now = rememberLiveNow()
    val hour = rememberHourFormat()
    var windowStart by remember { mutableLongStateOf(floorHalfHour(System.currentTimeMillis())) }
    /** O horario escolhido; 0 acompanha a hora atual. */
    var chosenTime by remember { mutableLongStateOf(0L) }
    var focusedChannel by remember { mutableStateOf<LiveChannel?>(null) }
    val cursor = maxOf(chosenTime, now)
    LaunchedEffect(now) {
        if (chosenTime <= now) {
            chosenTime = 0L
            windowStart = floorHalfHour(now)
        }
    }

    fun moveTo(time: Long) {
        chosenTime = if (time <= now) 0L else time
        val target = maxOf(time, now)
        if (target < windowStart || target >= windowStart + WINDOW_MS - HALF_HOUR_MS) {
            windowStart = floorHalfHour(target)
        }
    }

    /** true quando a tecla andou na grade; false devolve o foco para as categorias. */
    fun step(schedule: EpgSchedule?, forward: Boolean): Boolean {
        val current = schedule?.at(cursor)
        if (forward) {
            val next = schedule?.nextAfter(cursor)
            if (next != null && next.startMs < now + MAX_AHEAD_MS) moveTo(next.startMs)
            return true
        }
        if (chosenTime == 0L) return false
        val before = (current?.startMs ?: cursor) - 1
        moveTo(if (before <= now) now else schedule?.at(before)?.startMs ?: (before - HALF_HOUR_MS))
        return true
    }

    Column(Modifier.fillMaxSize()) {
        FocusedProgram(focusedChannel, focusedChannel?.let { epg?.schedule(it) }?.at(cursor), hour)
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 40.dp, bottom = 5.dp)) {
            Box(Modifier.width(CHANNEL_WIDTH))
            repeat((WINDOW_MS / HALF_HOUR_MS).toInt()) { index ->
                Text(
                    hour(windowStart + index * HALF_HOUR_MS),
                    color = NovoTokens.textSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f)
                )
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 40.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            var number = 0
            state.sections.forEachIndexed { sectionIndex, section ->
                val firstNumber = number + 1
                number += section.channels.size
                if (state.sections.size > 1 || section.title != null) {
                    item(key = "section-$sectionIndex", contentType = "title") {
                        Text(
                            section.title ?: stringResource(R.string.live_tv_other_channels),
                            color = NovoTokens.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = if (sectionIndex == 0) 0.dp else 8.dp, bottom = 2.dp)
                        )
                    }
                }
                itemsIndexed(section.channels, key = { _, it -> it.key }, contentType = { _, _ -> "channel" }) { index, channel ->
                    val schedule = remember(epg, channel) { epg?.schedule(channel) }
                    TimelineRow(
                        channel = channel,
                        number = firstNumber + index,
                        favorite = channel.key in state.favorites,
                        programs = remember(schedule, windowStart) { schedule?.between(windowStart, windowStart + WINDOW_MS).orEmpty() },
                        windowStart = windowStart,
                        now = now,
                        cursor = cursor,
                        loading = epg == null,
                        onStep = { step(schedule, it) },
                        onFocused = {
                            focusedChannel = channel
                            onFocused(channel)
                        },
                        onOpen = { onOpen(channel) },
                        onToggleFavorite = { onToggleFavorite(channel) },
                        modifier = Modifier
                            .then(if (channel.key == focusKey) Modifier.focusRequester(requester) else Modifier)
                            .focusProperties { left = selectedRequester }
                    )
                }
            }
        }
    }
}

@Composable
private fun FocusedProgram(channel: LiveChannel?, program: EpgProgram?, hour: (Long) -> String) {
    Column(Modifier.fillMaxWidth().height(44.dp).padding(start = 8.dp, end = 40.dp)) {
        if (channel == null) return@Column
        Text(
            program?.title ?: channel.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            if (program != null) {
                "${hour(program.startMs)} – ${hour(program.endMs)}  •  ${channel.name}"
            } else {
                stringResource(R.string.live_tv_no_schedule)
            },
            color = NovoTokens.textSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TimelineRow(
    channel: LiveChannel,
    number: Int,
    favorite: Boolean,
    programs: List<EpgProgram>,
    windowStart: Long,
    now: Long,
    cursor: Long,
    loading: Boolean,
    onStep: (Boolean) -> Boolean,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val description = programs.firstOrNull { cursor in it.startMs until it.endMs }?.title
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ROW_HEIGHT)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                val forward = when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    KeyEvent.KEYCODE_DPAD_LEFT -> false
                    else -> return@onPreviewKeyEvent false
                }
                native.action == KeyEvent.ACTION_DOWN && onStep(forward)
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onLongClick = onToggleFavorite,
                onClick = onOpen
            )
            .semantics { contentDescription = listOfNotNull(channel.name, description).joinToString(", ") },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.width(CHANNEL_WIDTH).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(62.dp).height(38.dp)
                    .clip(NovoTokens.shape)
                    .background(if (focused) NovoTokens.sourceCardFocused else NovoTokens.box)
                    .then(if (focused) Modifier.border(1.5.dp, NovoTokens.focus, NovoTokens.shape) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                if (channel.logo.isNullOrBlank()) {
                    Text(number.toString(), color = NovoTokens.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                } else {
                    LiveChannelLogo(channel, Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 5.dp), nameSize = 8.sp)
                }
            }
            Text(
                channel.name, color = if (focused) Color.White else NovoTokens.text, fontSize = 11.sp, lineHeight = 13.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
            if (favorite) {
                Icon(
                    painter = rememberRawSvgPainter(R.raw.novo_ic_star_fill, 10.dp),
                    contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp)
                )
            }
        }
        ProgramStrip(programs, windowStart, now, cursor.takeIf { focused }, focused, loading, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun ProgramStrip(
    programs: List<EpgProgram>,
    windowStart: Long,
    now: Long,
    cursor: Long?,
    focused: Boolean,
    loading: Boolean,
    modifier: Modifier
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds()) {
        val total = maxWidth
        fun position(time: Long): Dp = total * ((time - windowStart).coerceIn(0L, WINDOW_MS).toFloat() / WINDOW_MS)
        if (programs.isEmpty()) {
            Box(
                Modifier.fillMaxSize().clip(NovoTokens.shape).background(if (focused) NovoTokens.focus else NovoTokens.box)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    stringResource(if (loading) R.string.live_tv_loading else R.string.live_tv_no_schedule),
                    color = NovoTokens.contentSecondary(focused), fontSize = 11.5.sp, maxLines = 1
                )
            }
        }
        programs.forEach { program ->
            val start = position(program.startMs)
            val width = position(program.endMs) - start - 3.dp
            if (width <= 0.dp) return@forEach
            val chosen = cursor != null && cursor in program.startMs until program.endMs
            val onAir = now in program.startMs until program.endMs
            Box(
                Modifier
                    .offset(x = start).width(width).fillMaxHeight()
                    .clip(NovoTokens.shape)
                    .background(if (chosen) NovoTokens.focus else if (onAir) NovoTokens.chosen else NovoTokens.box)
                    .padding(horizontal = if (width > 70.dp) 9.dp else 4.dp.coerceAtMost(width / 2)),
                contentAlignment = Alignment.CenterStart
            ) {
                if (width > 38.dp) {
                    Text(
                        program.title, color = NovoTokens.content(chosen), fontSize = 11.5.sp, lineHeight = 14.sp,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                        // Programa curto: uma linha so, para nao partir a palavra em pedacos.
                        maxLines = if (width > 70.dp) 2 else 1, softWrap = width > 70.dp,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (now in windowStart until windowStart + WINDOW_MS && programs.isNotEmpty()) {
            Box(Modifier.offset(x = position(now)).width(2.dp).fillMaxHeight().background(NovoTokens.accent))
        }
    }
}
