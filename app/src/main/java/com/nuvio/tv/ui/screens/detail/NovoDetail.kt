package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.size
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.Video
import com.nuvio.tv.domain.model.WatchProgress
import com.nuvio.tv.ui.screens.player.formatTime
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.localizedGenreLabel
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import kotlinx.coroutines.delay
import java.util.Locale

// KALYFLIX: pagina do titulo no layout Novo. Medidas do Legacy (1920x1080) divididas por 2.
internal val NovoDetailMargin = 36.dp
private val LogoBase = 134.dp
private val ActionWidth = 330.dp
private val ActionHeight = 29.dp
private val SeasonPaneWidth = 248.dp
private val EpisodeRowHeight = 100.dp
private val EpisodeThumbWidth = 176.dp
internal val NovoEpisodeRowStep = EpisodeRowHeight + 8.dp
private const val ArtWidthFraction = 0.67f

/** Uma linha de texto da pagina do titulo. */
internal class NovoHeroAction(
    val text: String,
    val onClick: () -> Unit,
    val onLongPress: (() -> Unit)? = null,
    val enabled: Boolean = true,
    val progress: Float? = null,
    val trailing: String? = null,
    val focusRequester: FocusRequester? = null
)

/** A arte: so o canto de cima a direita, sumindo no preto a esquerda e embaixo. */
internal fun Modifier.novoArt(): Modifier = this
    .fillMaxWidth(ArtWidthFraction)
    .fillMaxHeight(ArtWidthFraction)
    .drawWithCache {
        val side = Brush.horizontalGradient(
            0f to Color.Black, 0.12f to Color.Black.copy(alpha = 0.86f),
            0.32f to Color.Black.copy(alpha = 0.40f), 0.55f to Color.Transparent
        )
        val floor = Brush.verticalGradient(
            0.45f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.62f), 1f to Color.Black
        )
        onDrawWithContent {
            drawContent()
            drawRect(side)
            drawRect(floor)
        }
    }

/** OK, OK segurado e MENU numa superficie que ja cuida do proprio foco. */
internal fun Modifier.novoClickable(
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null
): Modifier = composed {
    val tracker = rememberLongPressKeyTracker()
    var held by remember { mutableStateOf(false) }
    onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val confirm = native.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || native.keyCode == KeyEvent.KEYCODE_ENTER ||
            native.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (onLongPress == null || !enabled || (!confirm && native.keyCode != KeyEvent.KEYCODE_MENU)) {
            return@onPreviewKeyEvent false
        }
        if (native.keyCode == KeyEvent.KEYCODE_MENU) {
            if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) onLongPress()
            return@onPreviewKeyEvent true
        }
        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) held = false
        val consumed = tracker.handle(native, { true }) {
            held = true
            onLongPress()
        }
        // Soltar depois de segurar nao pode valer tambem como um toque.
        consumed || (native.action == KeyEvent.ACTION_UP && held)
    }.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        role = Role.Button,
        // Um item sem reproducao ainda recebe o foco: a lista nao pula de lugar.
        onClick = { if (enabled) onClick() }
    )
}

@Composable
internal fun NovoHero(
    meta: Meta,
    infoItems: List<String>,
    actions: List<NovoHeroAction>,
    onFocused: () -> Unit,
    onShowFullDescription: () -> Unit,
    onLeaveDown: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var logoFailed by remember(meta.logo) { mutableStateOf(false) }
    val genres = remember(meta.genres) {
        meta.genres.take(4).joinToString("  \u00B7  ") { localizedGenreLabel(context, it) }
    }
    val description = meta.description?.trim().orEmpty()
    Column(modifier = modifier.fillMaxSize().padding(start = NovoDetailMargin, end = NovoDetailMargin)) {
        Box(
            modifier = Modifier.height(LogoBase).fillMaxWidth(0.42f).padding(top = 28.dp),
            contentAlignment = Alignment.BottomStart
        ) {
            if (!meta.logo.isNullOrBlank() && !logoFailed) {
                AsyncImage(
                    model = remember(meta.logo) {
                        ImageRequest.Builder(context).data(meta.logo).crossfade(true).build()
                    },
                    contentDescription = meta.name,
                    onError = { logoFailed = true },
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = meta.name,
                    color = NovoTokens.text,
                    fontSize = 34.sp,
                    lineHeight = 38.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (infoItems.isNotEmpty()) {
            Text(
                text = infoItems.joinToString("   "),
                color = NovoTokens.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp).fillMaxWidth(0.6f)
            )
        }
        if (description.isNotEmpty()) {
            var truncated by remember(description) { mutableStateOf(false) }
            var focused by remember { mutableStateOf(false) }
            Text(
                text = description,
                color = NovoTokens.content(focused),
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (it.hasVisualOverflow) truncated = true },
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth(0.46f)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onFocused()
                    }
                    .focusProperties { canFocus = truncated }
                    .clip(NovoTokens.shape)
                    .background(if (focused) NovoTokens.focus else Color.Transparent)
                    .novoClickable(onClick = onShowFullDescription)
                    .padding(vertical = 2.dp)
            )
        }
        if (genres.isNotEmpty()) {
            Text(
                text = genres,
                color = NovoTokens.textSecondary,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp).fillMaxWidth(0.46f)
            )
        }
        Spacer(Modifier.height(12.dp))
        actions.forEachIndexed { index, action ->
            NovoActionRow(
                action = action,
                onFocused = onFocused,
                modifier = if (index == actions.lastIndex && onLeaveDown != null) {
                    Modifier.onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        if (native.keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) onLeaveDown()
                        true
                    }
                } else {
                    Modifier
                }
            )
        }
    }
}

@Composable
private fun NovoActionRow(action: NovoHeroAction, onFocused: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .width(ActionWidth)
            .height(ActionHeight)
            .then(action.focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clip(NovoTokens.shape)
            .background(if (focused) NovoTokens.focus else Color.Transparent)
            .novoClickable(action.enabled, action.onClick, action.onLongPress)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = action.text,
            color = if (action.enabled) NovoTokens.content(focused) else NovoTokens.contentSecondary(focused),
            fontSize = 14.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        action.progress?.let { progress ->
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.width(74.dp).height(3.dp)
                    .background(if (focused) NovoTokens.inkBorder else Color.White.copy(alpha = 0.28f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(NovoTokens.accent))
            }
        }
        action.trailing?.let {
            Spacer(Modifier.width(10.dp))
            Text(text = it, color = NovoTokens.contentSecondary(focused), fontSize = 11.sp, maxLines = 1)
        }
    }
}

/** A coluna da esquerda da tela de episodios: logo e temporadas, uma embaixo da outra. */
@Composable
internal fun NovoSeasonPane(
    meta: Meta,
    seasons: List<Int>,
    posters: Map<Int, String?>,
    ranges: List<IntRange>,
    selectedRange: IntRange?,
    onRangeSelected: (IntRange) -> Unit,
    selectedSeason: Int,
    selectedFocusRequester: FocusRequester,
    episodesFocusRequester: FocusRequester?,
    isFocusEnabled: Boolean,
    onSeasonSelected: (Int) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onEdge: (direction: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sorted = remember(seasons) { seasonTabOrder(seasons) }
    // As faixas (1-100, 101-200) da temporada aberta ficam logo abaixo dela.
    val entries = remember(sorted, selectedSeason, ranges) {
        sorted.flatMap { season ->
            listOf(NovoSeasonEntry(season)) +
                if (season == selectedSeason) ranges.map { NovoSeasonEntry(season, it) } else emptyList()
        }
    }
    val listState = rememberLazyListState(sorted.indexOf(selectedSeason).coerceAtLeast(0))
    var pending by remember { mutableStateOf<Int?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    val currentOnSelected by rememberUpdatedState(onSeasonSelected)
    LaunchedEffect(pending) {
        val target = pending ?: return@LaunchedEffect
        // Passar depressa pelas temporadas nao carrega todas.
        delay(150)
        currentOnSelected(target)
        pending = null
    }
    LaunchedEffect(selectedSeason, sorted) {
        val index = sorted.indexOf(selectedSeason)
        if (!hasFocus && index >= 0) listState.scrollToItem(index)
    }
    Column(modifier = modifier.width(SeasonPaneWidth).fillMaxHeight().padding(top = 26.dp)) {
        Box(Modifier.height(74.dp).fillMaxWidth().padding(bottom = 14.dp), contentAlignment = Alignment.BottomStart) {
            var failed by remember(meta.logo) { mutableStateOf(false) }
            if (!meta.logo.isNullOrBlank() && !failed) {
                AsyncImage(
                    model = meta.logo,
                    contentDescription = meta.name,
                    onError = { failed = true },
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = meta.name,
                    color = NovoTokens.text,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 20.dp),
            modifier = Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }
        ) {
            itemsIndexed(entries, key = { _, entry -> entry.key }) { index, entry ->
                val season = entry.season
                if (entry.range != null) {
                    NovoRangeRow(
                        range = entry.range,
                        isSelected = entry.range == selectedRange,
                        onSelected = { onRangeSelected(entry.range) },
                        modifier = Modifier
                            .verticalEdges(isFirst = false, isLast = index == entries.lastIndex, onEdge = onEdge)
                            .focusProperties {
                                canFocus = isFocusEnabled
                                if (episodesFocusRequester != null) end = episodesFocusRequester
                            }
                    )
                    return@itemsIndexed
                }
                val isSelected = season == selectedSeason
                val poster = posters[season]
                var focused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (posters.isEmpty()) 34.dp else 50.dp)
                        .then(if (isSelected) Modifier.focusRequester(selectedFocusRequester) else Modifier)
                        .verticalEdges(isFirst = index == 0, isLast = index == entries.lastIndex, onEdge = onEdge)
                        .focusProperties {
                            canFocus = isFocusEnabled
                            if (episodesFocusRequester != null) end = episodesFocusRequester
                        }
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) pending = season.takeIf { value -> value != selectedSeason }
                        }
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .clip(NovoTokens.shape)
                        .background(
                            when {
                                focused -> NovoTokens.focus
                                isSelected -> NovoTokens.chosen
                                else -> Color.Transparent
                            }
                        )
                        .novoClickable(
                            onClick = { onSeasonSelected(season) },
                            onLongPress = { onSeasonLongPress(season) }
                        )
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (posters.isNotEmpty()) {
                        AsyncImage(
                            model = poster,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .size(width = 28.dp, height = 42.dp)
                                .clip(NovoTokens.smallShape)
                                .background(NovoTokens.box)
                        )
                    }
                    Text(
                        text = if (season == 0) stringResource(R.string.episodes_specials)
                        else stringResource(R.string.episodes_season, season),
                        color = NovoTokens.content(focused),
                        fontSize = 14.sp,
                        fontWeight = if (isSelected || focused) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class NovoSeasonEntry(val season: Int, val range: IntRange? = null) {
    val key: String get() = if (range == null) "s$season" else "s${season}r${range.first}"
}

@Composable
private fun NovoRangeRow(range: IntRange, isSelected: Boolean, onSelected: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .then(modifier)
            .onFocusChanged { focused = it.isFocused }
            .semantics { selected = isSelected }
            .clip(NovoTokens.shape)
            .background(if (focused) NovoTokens.focus else Color.Transparent)
            .novoClickable(onClick = onSelected, onLongPress = onSelected)
            .padding(start = 26.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${range.first}\u2013${range.last}",
            color = NovoTokens.content(focused),
            fontSize = 12.sp,
            fontWeight = if (isSelected || focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

/** Nas pontas de uma lista dentro da pagina, cima e baixo saem dela em vez de procurar foco no meio. */
internal fun Modifier.verticalEdges(isFirst: Boolean, isLast: Boolean, onEdge: (Int) -> Unit): Modifier =
    onPreviewKeyEvent { event ->
        val native = event.nativeKeyEvent
        val direction = when {
            isFirst && native.keyCode == KeyEvent.KEYCODE_DPAD_UP -> -1
            isLast && native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> return@onPreviewKeyEvent false
        }
        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) onEdge(direction)
        true
    }

/** Um episodio por linha: imagem, titulo, duracao, estado e sinopse. */
@Composable
internal fun NovoEpisodeRow(
    episode: Video,
    progress: WatchProgress?,
    imdbRating: Double?,
    isMarkedWatched: Boolean,
    blurUnwatched: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    focusRequester: FocusRequester,
    seasonFocusRequester: FocusRequester?,
    isFocusEnabled: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onFocused: () -> Unit,
    onFocusRestored: (() -> Unit)?,
    onEdge: (direction: Int) -> Unit
) {
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    val watched = isMarkedWatched || progress?.isCompleted() == true
    val blur = blurUnwatched && !watched
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(EpisodeRowHeight)
            .focusRequester(focusRequester)
            .verticalEdges(isFirst, isLast, onEdge)
            .focusProperties {
                canFocus = isFocusEnabled
                if (seasonFocusRequester != null) start = seasonFocusRequester
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) {
                    onFocused()
                    onFocusRestored?.invoke()
                }
            }
            .clip(NovoTokens.shape)
            .background(if (focused) NovoTokens.focus else Color.Transparent)
            .novoClickable(onClick = onClick, onLongPress = onLongPress)
    ) {
        Box(
            modifier = Modifier.width(EpisodeThumbWidth).fillMaxHeight().clip(NovoTokens.shape).background(NovoTokens.box)
        ) {
            AsyncImage(
                model = remember(episode.thumbnail, blur) {
                    ImageRequest.Builder(context)
                        .data(episode.thumbnail)
                        .crossfade(true)
                        .apply { if (blur) transformations(com.nuvio.tv.ui.util.BlurTransformation()) }
                        .build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (progress?.isInProgress() == true && !watched) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp)
                        .background(Color.White.copy(alpha = 0.35f))
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(progress.progressPercentage.coerceIn(0f, 1f))
                            .background(NovoTokens.accent)
                    )
                }
            }
        }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = listOfNotNull(episode.episode?.toString(), episode.title).joinToString(". "),
                    color = NovoTokens.content(focused),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                val state = when {
                    episode.available == false -> stringResource(R.string.episodes_unavailable)
                    watched -> stringResource(R.string.episodes_cd_watched) + " \u2713"
                    progress?.isInProgress() == true && progress.duration > 0L ->
                        "-" + formatTime((progress.duration - progress.position).coerceAtLeast(0L))
                    else -> null
                }
                state?.let { Text(it, color = NovoTokens.contentSecondary(focused), fontSize = 11.sp, maxLines = 1) }
                imdbRating?.takeIf { it > 0.0 }?.let {
                    Text(
                        text = "\u2605 " + String.format(Locale.US, "%.1f", it),
                        color = NovoTokens.contentSecondary(focused),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
                episode.runtime?.takeIf { it > 0 }?.let {
                    Text(
                        text = formatRuntime(it.toString()).orEmpty(),
                        color = NovoTokens.contentSecondary(focused),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = episode.overview?.trim().orEmpty(),
                color = NovoTokens.contentSecondary(focused),
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
