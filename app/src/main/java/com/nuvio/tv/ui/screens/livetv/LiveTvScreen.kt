package com.nuvio.tv.ui.screens.livetv

import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.runtime.rememberCoroutineScope
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.data.livetv.LiveOpenRequest
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.domain.model.LiveHealth
import com.nuvio.tv.domain.model.LiveHealthState
import com.nuvio.tv.domain.model.LiveSource
import com.nuvio.tv.domain.model.liveGridIndex
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import kotlinx.coroutines.delay

// KALYFLIX: a guia "TV ao vivo". A esquerda os favoritos e as categorias de cada add-on; a direita
// os canais da categoria em foco. OK abre o canal direto, OK segurado guarda nos favoritos.

private const val COLUMNS = 4
private const val CATEGORY_FOCUS_DELAY_MS = 220L

@Composable
fun LiveTvScreen(
    viewModel: LiveTvViewModel = hiltViewModel(),
    onOpen: (LiveOpenRequest) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val latestOnOpen by rememberUpdatedState(onOpen)
    LaunchedEffect(viewModel) { viewModel.open.collect { latestOnOpen(it) } }

    Box(Modifier.fillMaxSize().background(NovoTokens.background)) {
        val sources = state.sources
        when {
            sources == null -> CenterMessage(stringResource(R.string.live_tv_loading), null)
            sources.isEmpty() -> CenterMessage(
                stringResource(R.string.live_tv_empty_title), stringResource(R.string.live_tv_empty_text)
            )
            else -> LiveTvContent(viewModel, state)
        }
        LiveTvNotice(state)
    }
    BackHandler(enabled = state.opening != null) { viewModel.cancelOpening() }
}

@Composable
private fun LiveTvContent(viewModel: LiveTvViewModel, state: LiveTvUiState) {
    val sources = state.visibleSources
    val epg by viewModel.epg.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    var focusedSource by remember { mutableStateOf<String?>(null) }
    val categoryState = rememberLazyListState()
    val selectedRequester = remember { FocusRequester() }
    val gridRequester = remember { FocusRequester() }
    val searchRequester = remember { FocusRequester() }
    var gridHasFocus by remember { mutableStateOf(false) }
    var gridChannelKey by remember(state.selectedKey, state.selectedGroup) { mutableStateOf<String?>(null) }
    var placed by remember { mutableStateOf(false) }
    val gridState = key(state.selectedKey, state.selectedGroup) { rememberLazyGridState() }
    val timelineState = key(state.selectedKey, state.selectedGroup) { rememberLazyListState() }

    // Ao abrir, o foco nasce na categoria escolhida; ao voltar do player, no canal que estava no ar.
    LaunchedEffect(state.selectedKey) {
        val selected = state.selectedKey ?: return@LaunchedEffect
        if (placed) return@LaunchedEffect
        placed = true
        val index = categoryIndex(sources, state, selected)
        if (index > 3) categoryState.scrollToItem(index - 3)
        val channel = viewModel.takeReturnChannel()
        val gridIndex = channel?.let { liveGridIndex(state.sections, it) } ?: -1
        if (gridIndex >= 0) {
            gridChannelKey = channel
            if (state.timeline) {
                timelineState.scrollToItem((gridIndex - 2).coerceAtLeast(0))
            } else if (gridState.layoutInfo.visibleItemsInfo.none { it.index == gridIndex }) {
                gridState.scrollToItem(gridIndex)
            }
        }
        val target = if (gridIndex >= 0) gridRequester else selectedRequester
        repeat(8) {
            withFrameNanos { }
            if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }

    val latestState by rememberUpdatedState(state)

    suspend fun revealCategory() {
        val index = latestState.selectedKey?.let { categoryIndex(latestState.visibleSources, latestState, it) } ?: return
        if (categoryState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            categoryState.scrollToItem((index - 3).coerceAtLeast(0))
        }
    }

    // Trocar de add-on refaz a lista, e a categoria escolhida pode ficar fora da tela: la ela nao
    // existe e o foco nao teria onde entrar.
    LaunchedEffect(state.sourceFilter, state.selectedKey) {
        if (!placed) return@LaunchedEffect
        withFrameNanos { }
        revealCategory()
    }

    val scope = rememberCoroutineScope()
    val focusJob = remember { arrayOfNulls<Job>(1) }

    /** Leva o foco ao alvo, rolando a lista ate ele quando preciso. */
    fun moveFocus(target: FocusRequester, reveal: suspend () -> Unit) {
        focusJob[0]?.cancel()
        if (runCatching { target.requestFocus() }.getOrDefault(false)) return
        focusJob[0] = scope.launch {
            repeat(8) {
                reveal()
                withFrameNanos { }
                if (runCatching { target.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }

    val focusCategory = { moveFocus(selectedRequester) { revealCategory() } }
    val focusGrid = {
        moveFocus(gridRequester) {
            val index = gridChannelKey?.let { liveGridIndex(latestState.sections, it) } ?: -1
            if (latestState.timeline) {
                timelineState.scrollToItem((index - 2).coerceAtLeast(0))
            } else {
                gridState.scrollToItem(index.coerceAtLeast(0))
            }
        }
    }

    // Outro texto na busca, outra lista: ela comeca do alto.
    val shownQuery = remember { arrayOf(state.query) }
    LaunchedEffect(state.query) {
        if (shownQuery[0] == state.query) return@LaunchedEffect
        shownQuery[0] = state.query
        gridChannelKey = null
        gridState.scrollToItem(0)
        timelineState.scrollToItem(0)
    }

    // Tirar um canal dentro dos Favoritos apaga o cartao em foco.
    val refocus = remember { booleanArrayOf(false) }
    LaunchedEffect(state.sections) {
        if (!refocus[0]) return@LaunchedEffect
        refocus[0] = false
        repeat(2) { withFrameNanos { } }
        val target = if (state.sections.isEmpty()) selectedRequester else gridRequester
        runCatching { target.requestFocus() }
    }

    BackHandler(enabled = gridHasFocus && state.opening == null) {
        focusCategory()
    }

    Column(Modifier.fillMaxSize().padding(top = 26.dp)) {
        LiveTvHeader(state, focusedSource?.let { health[it] })
        LiveTvChips(
            state = state,
            health = health,
            onSourceFocused = { source, focused ->
                if (focused) focusedSource = source else if (focusedSource == source) focusedSource = null
            },
            onDown = focusCategory,
            onSource = viewModel::setSourceFilter,
            onTimeline = viewModel::setTimeline
        )
        Row(Modifier.fillMaxSize().padding(top = 12.dp)) {
            CategoryColumn(
                sources = sources,
                health = health,
                state = state,
                listState = categoryState,
                selectedRequester = selectedRequester,
                onEnterGrid = focusGrid,
                onEnterSearch = { runCatching { searchRequester.requestFocus() } },
                onSelect = { key, group -> if (group == null) viewModel.select(key) else viewModel.selectGroup(key, group) },
                onRetry = viewModel::retry,
                modifier = Modifier.width(216.dp).fillMaxHeight()
            )
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onFocusChanged { gridHasFocus = it.hasFocus }
            ) {
                if (state.searching) {
                    SearchField(
                        query = state.query,
                        onQuery = viewModel::setQuery,
                        requester = searchRequester,
                        onDown = { if (latestState.sections.isNotEmpty()) focusGrid() },
                        onLeft = focusCategory
                    )
                }
                if (state.sections.isEmpty()) {
                    GridMessage(state)
                } else {
                    val focusKey = gridChannelKey?.takeIf { liveGridIndex(state.sections, it) >= 0 }
                        ?: state.sections.first().channels.first().key
                    val toggleFavorite = { channel: LiveChannel ->
                        refocus[0] = state.selectedKey == LIVE_FAVORITES_KEY
                        viewModel.toggleFavorite(channel)
                    }
                    if (state.timeline) {
                        LiveTimeline(
                            state = state,
                            epg = epg,
                            listState = timelineState,
                            focusKey = focusKey,
                            requester = gridRequester,
                            selectedRequester = selectedRequester,
                            onFocused = { gridChannelKey = it.key },
                            onOpen = viewModel::openChannel,
                            onToggleFavorite = toggleFavorite
                        )
                    } else ChannelGrid(
                        state = state,
                        epg = epg,
                        gridState = gridState,
                        focusKey = focusKey,
                        gridRequester = gridRequester,
                        selectedRequester = selectedRequester,
                        onFocused = { gridChannelKey = it.key },
                        onOpen = viewModel::openChannel,
                        onToggleFavorite = toggleFavorite
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveTvHeader(state: LiveTvUiState, focusedHealth: LiveHealth?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 40.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(stringResource(R.string.nav_live_tv), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (state.channelCount > 0) {
            val count = pluralStringResource(R.plurals.live_tv_channels, state.channelCount, state.channelCount)
            val suffix = when {
                state.loading -> "  \u2022  " + stringResource(R.string.live_tv_loading)
                state.failed -> "  \u2022  " + stringResource(R.string.live_tv_incomplete)
                else -> ""
            }
            Text(
                text = count + suffix,
                color = NovoTokens.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 14.dp, bottom = 3.dp)
            )
        }
        Box(Modifier.weight(1f))
        Text(
            focusedHealth?.let { healthText(it) } ?: stringResource(R.string.live_tv_hint),
            color = NovoTokens.textSecondary,
            fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 3.dp)
        )
    }
}

/** O filtro por add-on, quando ha mais de um, e a escolha entre cartoes e grade de horarios. */
@Composable
private fun LiveTvChips(
    state: LiveTvUiState,
    health: Map<String, LiveHealth>,
    onSourceFocused: (String, Boolean) -> Unit,
    onDown: () -> Unit,
    onSource: (String?) -> Unit,
    onTimeline: (Boolean) -> Unit
) {
    val sources = state.sources.orEmpty()
    val toCategories = Modifier.onArrow(KeyEvent.KEYCODE_DPAD_DOWN, onDown)
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 40.dp, top = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sources.size > 1) {
                item(key = "all") {
                    LiveChip(stringResource(R.string.live_tv_all_addons), state.sourceFilter == null, { onSource(null) }, toCategories)
                }
                items(sources, key = { it.addonBaseUrl }) { source ->
                    LiveChip(
                        source.name, state.sourceFilter == source.addonBaseUrl, { onSource(source.addonBaseUrl) },
                        toCategories.onFocusChanged { onSourceFocused(source.addonBaseUrl, it.isFocused) },
                        health = health[source.addonBaseUrl]
                    )
                }
            }
        }
        LiveChip(stringResource(R.string.live_tv_view_cards), !state.timeline, { onTimeline(false) }, toCategories.padding(start = 12.dp))
        LiveChip(stringResource(R.string.live_tv_view_timeline), state.timeline, { onTimeline(true) }, toCategories.padding(start = 6.dp))
    }
}

@Composable
private fun LiveChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, health: LiveHealth? = null) {
    var focused by remember { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .widthIn(max = 190.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(NovoTokens.shape)
            .background(if (focused) NovoTokens.focus else if (selected) NovoTokens.chosen else Color.Transparent)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        if (health != null) HealthDot(health, Modifier.padding(end = 7.dp))
        Text(
            text,
            color = NovoTokens.content(focused),
            fontSize = 12.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A seta faz so o que [action] manda; soltar a tecla segue o caminho de sempre. */
private fun Modifier.onArrow(keyCode: Int, action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    val native = event.nativeKeyEvent
    if (native.keyCode != keyCode || native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
    action()
    true
}

/** Verde: os canais testados abrem. Amarelo: so alguns. Vermelho: fora do ar. Cinza: ainda verificando. */
@Composable
private fun HealthDot(health: LiveHealth, modifier: Modifier) {
    val description = healthText(health)
    Box(
        modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(
                when (health.state) {
                    LiveHealthState.CHECKING -> Color(0xFF8A8A8A)
                    LiveHealthState.ONLINE -> Color(0xFF2FBF62)
                    LiveHealthState.PARTIAL -> Color(0xFFF2B03D)
                    LiveHealthState.OFFLINE -> Color(0xFFE5383B)
                }
            )
            .semantics { contentDescription = description }
    )
}

@Composable
private fun healthText(health: LiveHealth): String {
    val state = stringResource(
        when (health.state) {
            LiveHealthState.CHECKING -> R.string.live_tv_health_checking
            LiveHealthState.ONLINE -> R.string.live_tv_health_online
            LiveHealthState.PARTIAL -> R.string.live_tv_health_partial
            LiveHealthState.OFFLINE -> R.string.live_tv_health_offline
        }
    )
    if (health.tested == 0) return state
    return state + "  \u2022  " + stringResource(R.string.live_tv_health_sample, health.working, health.tested)
}

/** Favoritos ocupa a primeira linha; cada add-on tem uma linha de titulo antes das categorias dele. */
private fun categoryIndex(sources: List<LiveSource>, state: LiveTvUiState, key: String): Int {
    val group = state.groups.indexOfFirst { it.title == state.selectedGroup } + 1
    var index = 1
    sources.forEach { source ->
        index++
        val rows = state.rowKeys(source)
        val at = rows.indexOf(key)
        if (at >= 0) return index + at + group
        index += rows.size
    }
    return 0
}

@Composable
private fun CategoryColumn(
    sources: List<LiveSource>,
    health: Map<String, LiveHealth>,
    state: LiveTvUiState,
    listState: LazyListState,
    selectedRequester: FocusRequester,
    onEnterGrid: () -> Unit,
    onEnterSearch: () -> Unit,
    onSelect: (String, String?) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier
) {
    // Na busca, a direita sempre tem o campo, mesmo sem nenhum canal embaixo.
    val gridReady = state.searching || state.sections.isNotEmpty()
    val enter = if (state.searching) onEnterSearch else onEnterGrid

    @Composable
    fun row(key: String, title: String, subtitle: String?, group: LiveGroup? = null) {
        val selected = key == state.selectedKey && group?.title == state.selectedGroup
        CategoryRow(
            title = title,
            subtitle = subtitle,
            selected = selected,
            count = group?.count,
            onSelect = { onSelect(key, group?.title) },
            onOpen = { if (gridReady) enter() else if (state.failed) onRetry() },
            modifier = Modifier
                .then(if (selected) Modifier.focusRequester(selectedRequester) else Modifier)
                .focusProperties { right = FocusRequester.Cancel }
                .then(if (selected && gridReady) Modifier.onArrow(KeyEvent.KEYCODE_DPAD_RIGHT, enter) else Modifier)
        )
    }

    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        item(key = LIVE_FAVORITES_KEY) { row(LIVE_FAVORITES_KEY, stringResource(R.string.live_tv_favorites), null) }
        sources.forEachIndexed { index, source ->
            item(key = "source-$index") {
                Row(
                    Modifier.padding(start = 10.dp, top = 12.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    health[source.addonBaseUrl]?.let { HealthDot(it, Modifier.padding(end = 6.dp)) }
                    Text(
                        source.name,
                        color = NovoTokens.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item(key = "$index-search") { row(liveSearchKey(source), stringResource(R.string.live_tv_search), null) }
            if (source.addonBaseUrl in state.recentSources) {
                item(key = "$index-recents") { row(liveRecentsKey(source), stringResource(R.string.live_tv_recents), null) }
            }
            source.categories.forEach { category ->
                item(key = "$index-${category.key}") { row(category.key, category.title, category.subtitle) }
                if (category.key == state.selectedKey) {
                    items(state.groups, key = { "$index-${category.key}#${it.title}" }) { row(category.key, it.title, null, it) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CategoryRow(
    title: String,
    subtitle: String?,
    count: Int?,
    selected: Boolean,
    onSelect: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val latestSelect by rememberUpdatedState(onSelect)
    // So pede os canais quando o foco para na linha.
    LaunchedEffect(focused) {
        if (focused && !selected) {
            delay(CATEGORY_FOCUS_DELAY_MS)
            latestSelect()
        }
    }
    val background = when {
        focused -> NovoTokens.focus
        selected -> NovoTokens.chosen
        else -> Color.Transparent
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .clip(NovoTokens.shape)
            .background(background)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
                onClick = { if (selected) onOpen() else onSelect() }
            )
            .semantics { this.selected = selected }
            .padding(start = if (count == null) 10.dp else 24.dp, end = 10.dp)
            .padding(vertical = if (subtitle == null) 8.dp else 5.dp)
    ) {
        Text(
            if (count == null) title else "$title  $count", color = NovoTokens.content(focused), fontSize = 13.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (subtitle != null) {
            Text(
                subtitle, color = NovoTokens.contentSecondary(focused), fontSize = 9.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ChannelGrid(
    state: LiveTvUiState,
    epg: LiveEpg?,
    gridState: LazyGridState,
    focusKey: String,
    gridRequester: FocusRequester,
    selectedRequester: FocusRequester,
    onFocused: (LiveChannel) -> Unit,
    onOpen: (LiveChannel) -> Unit,
    onToggleFavorite: (LiveChannel) -> Unit
) {
    val titled = state.sections.size > 1
    val now = rememberLiveNow()
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        state = gridState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 8.dp, end = 40.dp, top = 4.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        var number = 0
        state.sections.forEachIndexed { sectionIndex, section ->
            val firstNumber = number + 1
            number += section.channels.size
            if (titled || section.title != null) {
                item(key = "section-$sectionIndex", span = { GridItemSpan(maxLineSpan) }, contentType = "title") {
                    Text(
                        section.title ?: stringResource(R.string.live_tv_other_channels),
                        color = NovoTokens.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = if (sectionIndex == 0) 0.dp else 8.dp)
                    )
                }
            }
            itemsIndexed(section.channels, key = { _, it -> it.key }, contentType = { _, _ -> "channel" }) { index, channel ->
                val schedule = remember(epg, channel) { epg?.schedule(channel) }
                ChannelCard(
                    channel = channel,
                    program = remember(schedule, now) { schedule?.at(now)?.title },
                    number = firstNumber + index,
                    favorite = channel.key in state.favorites,
                    onFocused = { onFocused(channel) },
                    onOpen = { onOpen(channel) },
                    onToggleFavorite = { onToggleFavorite(channel) },
                    modifier = Modifier
                        .then(if (channel.key == focusKey) Modifier.focusRequester(gridRequester) else Modifier)
                        .then(
                            if (index % COLUMNS == 0) {
                                Modifier.focusProperties { left = selectedRequester }
                            } else {
                                Modifier
                            }
                        )
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChannelCard(
    channel: LiveChannel,
    program: String?,
    number: Int,
    favorite: Boolean,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val favoriteLabel = stringResource(R.string.live_tv_favorites)
    Column(
        modifier = modifier
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onLongClick = onToggleFavorite,
                onClick = onOpen
            )
            .semantics { contentDescription = if (favorite) "${channel.name}, $favoriteLabel" else channel.name }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(NovoTokens.shape)
                .background(if (focused) NovoTokens.sourceCardFocused else NovoTokens.box)
                .then(if (focused) Modifier.border(2.dp, NovoTokens.focus, NovoTokens.shape) else Modifier),
            contentAlignment = Alignment.Center
        ) {
            LiveChannelLogo(channel, Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp))
            if (favorite) {
                Icon(
                    painter = rememberRawSvgPainter(R.raw.novo_ic_star_fill, 12.dp),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(12.dp)
                )
            }
        }
        Row(Modifier.padding(top = 5.dp)) {
            Text(
                number.toString(), color = NovoTokens.textSecondary, fontSize = 11.sp,
                modifier = Modifier.padding(end = 6.dp)
            )
            Text(
                channel.name,
                color = if (focused) Color.White else NovoTokens.text,
                fontSize = 11.5.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        // A linha existe em todo cartao, para as fileiras terem a mesma altura.
        Text(
            program.orEmpty(), color = NovoTokens.textSecondary, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp)
        )
    }
}

/** A marca do canal inteira na caixa; sem marca, o nome. */
@Composable
internal fun LiveChannelLogo(channel: LiveChannel, modifier: Modifier, nameSize: TextUnit = 13.sp) {
    var failed by remember(channel.logo) { mutableStateOf(false) }
    if (!channel.logo.isNullOrBlank() && !failed) {
        AsyncImage(
            model = channel.logo,
            contentDescription = null,
            onError = { failed = true },
            contentScale = ContentScale.Fit,
            modifier = modifier
        )
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text(
                channel.name, color = NovoTokens.text, fontSize = nameSize, lineHeight = nameSize * 1.2f, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** O campo da busca: OK abre o teclado, baixo vai para os canais. */
@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    requester: FocusRequester,
    onDown: () -> Unit,
    onLeft: () -> Unit
) {
    val input = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    val hadFocus = remember { booleanArrayOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    // Espera o campo aceitar o foco antes de pedir: fora da digitacao as setas passam por cima dele.
    LaunchedEffect(typing) {
        if (!typing) return@LaunchedEffect
        withFrameNanos { }
        runCatching { input.requestFocus() }
        keyboard?.show()
    }
    fun stopTyping() {
        keyboard?.hide()
        runCatching { requester.requestFocus() }
    }
    Row(
        Modifier
            .padding(start = 8.dp, end = 40.dp, bottom = 12.dp)
            .fillMaxWidth()
            .height(36.dp)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && native.action == KeyEvent.ACTION_DOWN) {
                    keyboard?.hide()
                    onDown()
                    true
                } else if (!typing && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && native.action == KeyEvent.ACTION_DOWN) {
                    onLeft()
                    true
                } else false
            }
            .clip(NovoTokens.shape)
            .background(if (typing) NovoTokens.chosen else NovoTokens.box)
            .then(if (focused || typing) Modifier.border(2.dp, NovoTokens.focus, NovoTokens.shape) else Modifier)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { typing = true }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(stringResource(R.string.live_tv_search_hint), color = NovoTokens.textSecondary, fontSize = 13.sp, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { stopTyping() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(input)
                    .focusProperties { canFocus = typing }
                    .onFocusChanged {
                        // O primeiro aviso, ainda sem foco, nao encerra a digitacao que acabou de comecar.
                        if (!it.isFocused && hadFocus[0]) typing = false
                        hadFocus[0] = it.isFocused
                    }
            )
        }
    }
}

@Composable
private fun GridMessage(state: LiveTvUiState) {
    when {
        state.searching && !state.loading && !state.failed ->
            CenterMessage(stringResource(R.string.live_tv_search_empty), null)
        state.loading -> CenterMessage(stringResource(R.string.live_tv_loading), null)
        state.selectedKey == LIVE_FAVORITES_KEY -> CenterMessage(
            stringResource(R.string.live_tv_no_favorites_title), stringResource(R.string.live_tv_no_favorites_text)
        )
        state.failed -> CenterMessage(
            stringResource(R.string.live_tv_failed_title), stringResource(R.string.live_tv_failed_text)
        )
        else -> CenterMessage(stringResource(R.string.live_tv_no_channels), null)
    }
}

@Composable
private fun CenterMessage(title: String, text: String?) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 48.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = NovoTokens.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (text != null) {
            Text(
                text, color = NovoTokens.textSecondary, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp).widthIn(max = 440.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.LiveTvNotice(state: LiveTvUiState) {
    val text = when {
        state.opening != null -> stringResource(R.string.live_tv_opening, state.opening.name)
        state.notice != null -> stringResource(state.notice.text, state.notice.channelName)
        else -> return
    }
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = 28.dp)
            .height(36.dp)
            .clip(NovoTokens.shape)
            .background(NovoTokens.pill)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
