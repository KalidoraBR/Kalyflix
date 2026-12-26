package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.theme.LocalNovoLogoSizes
import com.nuvio.tv.ui.components.NuvioDialog
import androidx.compose.ui.unit.TextUnit
import androidx.activity.compose.BackHandler
import androidx.annotation.RawRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.tv.material3.Icon
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import androidx.tv.material3.LocalTextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.CompositionLocalProvider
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
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.localizedGenreLabel
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

// KALYFLIX: pagina do titulo e tela de episodios do Legacy (detail.c, nlHero e nlEpisodios), nas
// medidas da tela dele: pixels de 1080p com a interface em 85%, divididos por 2.
private val HeroStart = 41.dp
private val HeroTextWidth = 280.dp
private val HeroLogoWidth = 290.dp
private val HeroLogoHeight = 100.dp
// Mais largo que isso o logo cobriria o centro da arte.
private val HeroLogoMaxWidth = 430.dp
/** Sobra minima em cima e embaixo do bloco. */
private val HeroMargin = 24.dp
private const val LOGO_WAIT_MS = 450L

/** Proporcao (largura / altura) dos logos ja vistos, para a pagina nascer no lugar certo. */
private val logoAspects = android.util.LruCache<String, Float>(200)
private val ActionInset = 9.5.dp
private val ActionWidth = 263.dp
private val ActionHeight = 28.dp
private val SeasonRowHeight = 45.dp
private val EpisodeRowHeight = 117.dp
private val EpisodeThumbWidth = 176.dp
private val EpisodesTop = 40.dp
internal val NovoEpisodeRowSpacing = 6.dp
internal val NovoEpisodeRowStep = EpisodeRowHeight + NovoEpisodeRowSpacing
internal val NovoEpisodesPadding = PaddingValues(top = EpisodesTop, bottom = 28.dp)
internal const val ArtWidthFraction = 0.67f

/** Uma linha da pagina do titulo: icone e nome. */
internal class NovoHeroAction(
    val text: String,
    @RawRes val icon: Int,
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

/**
 * A pagina enquanto os dados chegam: a mesma arte, no mesmo lugar em que vai ficar. Se demorar,
 * o contorno do texto e dos botoes aparece devagar.
 */
@Composable
internal fun NovoDetailLoading(artRequest: ImageRequest?, artAlpha: () -> Float) {
    Box(Modifier.fillMaxSize()) {
        if (artRequest != null) {
            AsyncImage(
                model = artRequest,
                contentDescription = null,
                modifier = Modifier.align(Alignment.TopEnd)
                    // A camada inteira, com as bordas: no ModulateAlpha o esfumado tambem ficaria
                    // transparente e a arte apareceria como um quadrado.
                    .graphicsLayer { alpha = artAlpha() }
                    .novoArt(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopEnd
            )
        }
        val outline = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            delay(900)
            outline.animateTo(1f, tween(durationMillis = 400))
        }
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = outline.value }) {
            Column(
                Modifier.padding(start = HeroStart, top = maxHeight * 0.27f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (width in listOf(120.dp, HeroTextWidth, HeroTextWidth, 180.dp)) {
                    Box(Modifier.width(width).height(9.dp).background(NovoTokens.box, NovoTokens.shape))
                }
            }
            Column(
                Modifier.padding(start = HeroStart, top = maxHeight * 0.55f),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                repeat(4) { Box(Modifier.width(150.dp).height(12.dp).background(NovoTokens.box, NovoTokens.shape)) }
            }
        }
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
    year: String?,
    detail: String?,
    imdbRating: String?,
    ratings: (@Composable () -> Unit)?,
    actions: List<NovoHeroAction>,
    moreActions: List<NovoHeroAction>,
    moreFocusRequester: FocusRequester?,
    onFocused: () -> Unit,
    height: Dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var logoFailed by remember(meta.logo) { mutableStateOf(false) }
    val logoScale = com.nuvio.tv.core.poster.KfxArt
        .shownLogoSize(LocalNovoLogoSizes.current.title, meta.id, meta.imdbId) / 100f
    var logoAspect by remember(meta.logo) { mutableStateOf(meta.logo?.let(logoAspects::get)) }
    var moreOpen by remember(meta.id) { mutableStateOf(false) }
    val ownMoreRequester = remember { FocusRequester() }
    val moreRequester = moreFocusRequester ?: ownMoreRequester
    val genres = remember(meta.genres) {
        meta.genres.take(3).joinToString("  \u2022  ") { localizedGenreLabel(context, it) }
    }
    val description = meta.description?.trim().orEmpty()
    // Texto e botoes entram juntos, depois do quadro pesado da montagem.
    var appeared by rememberSaveable(meta.id) { mutableStateOf(false) }
    val appear = remember(meta.id) { Animatable(if (appeared) 1f else 0f) }
    val currentLogo by rememberUpdatedState(meta.logo)
    LaunchedEffect(meta.id) {
        if (appeared) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        // Espera um instante pelo logo: a altura dele decide onde o bloco comeca.
        withTimeoutOrNull(LOGO_WAIT_MS) {
            snapshotFlow { currentLogo.isNullOrBlank() || logoFailed || logoAspect != null }.first { it }
        }
        appear.animateTo(1f, tween(durationMillis = 220))
        appeared = true
    }
    val density = LocalDensity.current
    var blockHeight by remember { mutableStateOf(0.dp) }
    CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
        Box(
            modifier = modifier.fillMaxWidth().height(height).graphicsLayer {
                alpha = appear.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            },
            contentAlignment = Alignment.CenterStart
        ) {
            // Logo, dados e botoes sao um bloco so, no meio da altura da tela. O logo e medido por
            // ultimo (weight): se nao couber tudo, quem diminui e ele, nunca os botoes.
            Column(
                Modifier
                    .heightIn(max = height - HeroMargin * 2)
                    .onSizeChanged { blockHeight = with(density) { it.height.toDp() } }
            ) {
                val logo = meta.logo
                if (!logo.isNullOrBlank() && !logoFailed) {
                    val aspect = logoAspect ?: (HeroLogoWidth / HeroLogoHeight)
                    val maxWidth = minOf(HeroLogoWidth * logoScale, HeroLogoMaxWidth)
                    val logoWidth = minOf(maxWidth, HeroLogoHeight * logoScale * aspect)
                    AsyncImage(
                        model = remember(logo) { ImageRequest.Builder(context).data(logo).crossfade(true).build() },
                        contentDescription = meta.name,
                        onSuccess = { result ->
                            val size = result.painter.intrinsicSize
                            if (size.isSpecified && size.width > 0f && size.height > 0f) {
                                (size.width / size.height).let {
                                    logoAspects.put(logo, it)
                                    logoAspect = it
                                }
                            }
                        },
                        onError = { logoFailed = true },
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .padding(start = HeroStart)
                            .size(width = logoWidth, height = logoWidth / aspect)
                    )
                } else {
                    Text(
                        text = meta.name,
                        color = Color.White,
                        fontSize = 24.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = HeroStart).width(HeroTextWidth)
                    )
                }
                Column(Modifier.padding(start = HeroStart).width(HeroTextWidth)) {
                Row(
                    // As notas podem passar da largura do texto, como no Legacy.
                    modifier = Modifier.padding(top = 14.dp).height(18.dp)
                        .wrapContentWidth(Alignment.Start, unbounded = true),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    year?.let { NovoMetaText(it) }
                    meta.ageRating?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        Text(
                            text = it,
                            color = NovoTokens.text,
                            fontSize = 8.5.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier
                                .border(0.75.dp, Color.White.copy(alpha = 0.55f), NovoTokens.shape)
                                .padding(horizontal = 4.5.dp, vertical = 1.5.dp)
                        )
                    }
                    detail?.let { NovoMetaText(it) }
                    imdbRating?.let { NovoImdbRating(it, NovoTokens.text) }
                    ratings?.invoke()
                }
                if (description.isNotEmpty()) {
                    Text(
                        text = description,
                        color = Color(0xFFE2E2E2),
                        fontSize = 11.5.sp,
                        lineHeight = 15.7.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 9.dp)
                    )
                }
                if (genres.isNotEmpty()) {
                    Text(
                        text = genres,
                        color = Color(0xFFA0A0A0),
                        fontSize = 9.5.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 9.dp)
                    )
                }
                }
                Column(Modifier.padding(start = HeroStart - ActionInset, top = 30.dp)) {
                actions.forEach { NovoActionRow(it, Modifier.width(ActionWidth), onFocused) }
                if (moreActions.isNotEmpty()) {
                    NovoActionRow(
                        action = NovoHeroAction(
                            text = stringResource(R.string.novo_detail_more),
                            icon = R.raw.novo_ic_ellipsis,
                            onClick = { moreOpen = true },
                            focusRequester = moreRequester
                        ),
                        modifier = Modifier.width(ActionWidth),
                        onFocused = onFocused,
                        chosen = moreOpen
                    )
                }
                }
            }
            if (moreOpen) {
                NovoMoreMenu(
                    actions = moreActions,
                    onDismiss = {
                        moreRequester.requestFocus()
                        moreOpen = false
                    },
                    // A caixa abre ao lado da lista, com a base na linha "Mais opcoes".
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            start = HeroStart - ActionInset + ActionWidth + 10.dp,
                            bottom = ((height - blockHeight) / 2).coerceAtLeast(0.dp)
                        )
                )
            }
        }
    }
}

@Composable
private fun NovoMetaText(text: String) {
    Text(text = text, color = NovoTokens.text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
private fun NovoImdbRating(value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "IMDb",
            color = Color(0xFF08131B),
            fontSize = 7.5.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            modifier = Modifier.clip(NovoTokens.shape).background(Color(0xFFF5C518))
                .padding(horizontal = 3.dp, vertical = 1.dp)
        )
        Text(text = value, color = color, fontSize = 9.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

/** O alto da tela de avaliacoes, elenco e comentarios: so o logo, para o conteudo ter a tela toda. */
@Composable
internal fun NovoInfoHeader(meta: Meta) {
    Box(
        modifier = Modifier.fillMaxWidth().height(104.dp).padding(start = 48.dp, bottom = 14.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        var failed by remember(meta.logo) { mutableStateOf(false) }
        if (!meta.logo.isNullOrBlank() && !failed) {
            AsyncImage(
                model = meta.logo,
                contentDescription = meta.name,
                onError = { failed = true },
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomStart,
                modifier = Modifier.width(200.dp).height(56.dp)
            )
        } else {
            Text(
                text = meta.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** "Mais opcoes": o que se usa menos, numa caixa que prende o foco ate fechar. */
@Composable
private fun NovoMoreMenu(actions: List<NovoHeroAction>, onDismiss: () -> Unit, modifier: Modifier) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    BackHandler(onBack = onDismiss)
    Column(
        modifier = modifier
            .width(224.dp)
            .clip(NovoTokens.shape)
            .background(NovoTokens.box)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (native.action == KeyEvent.ACTION_DOWN && native.repeatCount == 0) onDismiss()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> true
                    else -> false
                }
            }
            .padding(7.dp)
    ) {
        actions.forEachIndexed { index, action ->
            NovoActionRow(
                action = NovoHeroAction(
                    text = action.text,
                    icon = action.icon,
                    onClick = {
                        onDismiss()
                        action.onClick()
                    },
                    enabled = action.enabled
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                    .verticalEdges(index == 0, index == actions.lastIndex) { },
                onFocused = { },
                height = 32.dp
            )
        }
    }
}

/** O menu de segurar OK numa temporada ou num episodio: uma caixa pequena, como no Legacy. */
@Composable
internal fun NovoOptionsMenu(title: String, subtitle: String?, actions: List<NovoHeroAction>, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    val initial = actions.indexOfFirst { it.enabled }.coerceAtLeast(0)
    NuvioDialog(
        onDismiss = onDismiss,
        title = "",
        width = 350.dp,
        contentPadding = 7.dp,
        contentSpacing = 0.dp
    ) {
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
            Column(Modifier.padding(start = ActionInset, end = ActionInset, top = 6.dp, bottom = 8.dp)) {
                Text(
                    text = title, color = Color.White, fontSize = 12.5.sp, lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                subtitle?.let {
                    Text(
                        text = it, color = NovoTokens.textSecondary, fontSize = 9.5.sp, lineHeight = 13.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            actions.forEachIndexed { index, action ->
                NovoActionRow(
                    action = action,
                    modifier = Modifier.fillMaxWidth()
                        .then(if (index == initial) Modifier.focusRequester(first) else Modifier),
                    onFocused = { },
                    height = 30.dp,
                    fontSize = 11.5.sp
                )
            }
        }
    }
}

@Composable
private fun NovoActionRow(
    action: NovoHeroAction,
    modifier: Modifier,
    onFocused: () -> Unit,
    height: Dp = ActionHeight,
    chosen: Boolean = false,
    fontSize: TextUnit = 13.5.sp
) {
    var focused by remember { mutableStateOf(false) }
    val color = if (action.enabled) NovoTokens.content(focused) else NovoTokens.contentSecondary(focused)
    Row(
        modifier = modifier
            .height(height)
            .padding(vertical = 1.dp)
            .novoActionSurface(action, focused, if (chosen) NovoTokens.chosen else Color.Transparent) {
                focused = it
                if (it) onFocused()
            }
            .padding(horizontal = ActionInset),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = rememberRawSvgPainter(action.icon),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(12.dp)
        )
        Text(
            text = action.text,
            color = color,
            fontSize = fontSize,
            lineHeight = 16.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).weight(1f)
        )
        action.progress?.let { progress ->
            Box(
                Modifier.padding(start = 10.dp).width(42.dp).height(2.dp)
                    .background(if (focused) NovoTokens.inkBorder else Color.White.copy(alpha = 0.28f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(NovoTokens.accent))
            }
        }
        action.trailing?.let {
            Text(
                text = it, color = NovoTokens.contentSecondary(focused), fontSize = 9.sp, maxLines = 1,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

private fun Modifier.novoActionSurface(
    action: NovoHeroAction,
    focused: Boolean,
    idle: Color,
    onFocusChange: (Boolean) -> Unit
): Modifier = this
    .then(action.focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
    .onFocusChanged { onFocusChange(it.isFocused) }
    .clip(NovoTokens.shape)
    .background(if (focused) NovoTokens.focus else idle)
    .novoClickable(action.enabled, action.onClick, action.onLongPress)

/** A coluna da esquerda da tela de episodios: logo, temporadas e o episodio aleatorio. */
@Composable
internal fun NovoSeasonPane(
    meta: Meta,
    seasons: List<Int>,
    episodeCounts: Map<Int, Int>,
    ranges: List<IntRange>,
    selectedRange: IntRange?,
    onRangeSelected: (IntRange) -> Unit,
    selectedSeason: Int,
    selectedFocusRequester: FocusRequester,
    episodesFocusRequester: FocusRequester?,
    isFocusEnabled: Boolean,
    onSeasonSelected: (Int) -> Unit,
    onSeasonLongPress: (Int) -> Unit,
    onRandomEpisode: (() -> Unit)?,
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
    val stay: (Int) -> Unit = { }
    val lastRow = entries.lastIndex + if (onRandomEpisode != null) 1 else 0
    Column(modifier = modifier.padding(start = 36.dp).width(248.dp).fillMaxHeight()) {
        // O tamanho proprio do titulo tambem respeita o limite de 130% desta tela.
        val logoScale = minOf(
            com.nuvio.tv.core.poster.KfxArt
                .shownLogoSize(LocalNovoLogoSizes.current.episodes, meta.id, meta.imdbId),
            130
        ) / 100f
        Box(
            Modifier.height(98.dp + 60.dp * (logoScale - 1f).coerceAtLeast(0f)).padding(start = 12.dp),
            contentAlignment = Alignment.BottomStart
        ) {
            var failed by remember(meta.logo) { mutableStateOf(false) }
            if (!meta.logo.isNullOrBlank() && !failed) {
                AsyncImage(
                    model = meta.logo,
                    contentDescription = meta.name,
                    onError = { failed = true },
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart,
                    modifier = Modifier
                        .wrapContentWidth(Alignment.Start, unbounded = true)
                        .width(200.dp * logoScale)
                        .height(60.dp * logoScale)
                )
            } else {
                Text(
                    text = meta.name,
                    color = Color.White,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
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
                            .verticalEdges(isFirst = false, isLast = index == lastRow, onEdge = stay)
                            .focusProperties {
                                canFocus = isFocusEnabled
                                if (episodesFocusRequester != null) end = episodesFocusRequester
                            }
                    )
                    return@itemsIndexed
                }
                val isSelected = season == selectedSeason
                var focused by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(SeasonRowHeight)
                        .then(if (isSelected) Modifier.focusRequester(selectedFocusRequester) else Modifier)
                        .verticalEdges(isFirst = index == 0, isLast = index == lastRow, onEdge = stay)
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
                    Column {
                        Text(
                            text = if (season == 0) stringResource(R.string.episodes_specials)
                            else stringResource(R.string.episodes_season, season),
                            color = when {
                                focused -> NovoTokens.ink
                                isSelected -> Color.White
                                else -> Color(0xFFB2B2B2)
                            },
                            fontSize = 13.5.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        episodeCounts[season]?.let { count ->
                            Text(
                                text = pluralStringResource(R.plurals.novo_detail_episodes, count, count),
                                color = if (focused) NovoTokens.inkSecondary else Color(0xFF969696),
                                fontSize = 9.sp,
                                lineHeight = 12.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
            if (onRandomEpisode != null) {
                item(key = "random") {
                    NovoActionRow(
                        action = NovoHeroAction(
                            text = stringResource(R.string.novo_detail_random),
                            icon = R.raw.novo_ic_shuffle,
                            onClick = onRandomEpisode
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalEdges(isFirst = false, isLast = true, onEdge = stay)
                            .focusProperties {
                                canFocus = isFocusEnabled
                                if (episodesFocusRequester != null) end = episodesFocusRequester
                            },
                        onFocused = { },
                        height = 33.dp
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
    onFocusRestored: (() -> Unit)?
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
            .verticalEdges(isFirst, isLast) { }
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
            modifier = Modifier.padding(9.dp).width(EpisodeThumbWidth).fillMaxHeight()
                .clip(NovoTokens.shape).background(Color(0xFF222222)),
            contentAlignment = Alignment.Center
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
            val seen = if (watched) 1f else progress?.takeIf { it.isInProgress() }?.progressPercentage
            if (seen != null) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).fillMaxWidth().height(2.5.dp)
                        .background(Color.White.copy(alpha = 0.35f))
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(seen.coerceIn(0f, 1f)).background(NovoTokens.accent)
                    )
                }
            }
            if (focused) {
                Box(
                    modifier = Modifier.size(34.dp).background(Color(0xB80D0D0D), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.9f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = rememberRawSvgPainter(R.raw.novo_ic_play),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
            Column(modifier = Modifier.weight(1f).padding(start = 7.dp, end = 13.dp, top = 11.dp)) {
                val secondary = NovoTokens.contentSecondary(focused)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = listOfNotNull(episode.episode?.toString(), episode.title).joinToString(". "),
                        color = NovoTokens.content(focused),
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    episode.runtime?.takeIf { it > 0 }?.let {
                        Text(formatRuntime(it.toString()).orEmpty(), color = secondary, fontSize = 9.sp, maxLines = 1)
                    }
                }
                val state = when {
                    episode.available == false -> stringResource(R.string.episodes_unavailable)
                    watched -> stringResource(R.string.episodes_cd_watched)
                    progress?.isInProgress() == true -> remainingRuntime(progress)?.let {
                        stringResource(R.string.novo_detail_left, it)
                    }
                    else -> null
                }
                val rating = imdbRating?.takeIf { it > 0.0 }
                if (rating != null || state != null) {
                    Row(
                        modifier = Modifier.padding(top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        rating?.let { NovoImdbRating(String.format(Locale.getDefault(), "%.1f", it), secondary) }
                        state?.let {
                            Text(
                                text = if (rating != null) "  \u2022  $it" else it,
                                color = secondary, fontSize = 9.sp, maxLines = 1
                            )
                        }
                    }
                }
                Text(
                    text = episode.overview?.trim().orEmpty(),
                    color = if (focused) Color(0xFF3C3C3C) else Color(0xFFBEBEBE),
                    fontSize = 11.sp,
                    lineHeight = 14.5.sp,
                    maxLines = if (rating != null || state != null) 4 else 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }
    }
}

/** Quanto falta, em minutos inteiros: "24m". */
internal fun remainingRuntime(progress: WatchProgress): String? {
    if (progress.duration <= 0L) return null
    val minutes = ((progress.duration - progress.position).coerceAtLeast(0L) + 59_999L) / 60_000L
    return formatRuntime(minutes.coerceAtLeast(1L).toString())
}

/** O episodio em foco e o segundo da tela, para se ver o que vem antes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberEpisodesBringIntoViewSpec(): BringIntoViewSpec {
    val target = with(LocalDensity.current) { (EpisodesTop + NovoEpisodeRowStep).toPx() }
    return remember(target) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                offset - target
        }
    }
}

/** A tela de episodios: cobre a pagina do titulo, que fica parada embaixo. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NovoEpisodesScreen(
    backEnabled: Boolean,
    onBack: () -> Unit,
    seasonPane: @Composable () -> Unit,
    episodes: @Composable () -> Unit
) {
    BackHandler(enabled = backEnabled, onBack = onBack)
    CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(letterSpacing = 0.sp)) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.955f))
        ) {
            seasonPane()
            Box(Modifier.padding(start = 36.dp, end = 45.dp).weight(1f).fillMaxHeight()) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides rememberEpisodesBringIntoViewSpec()) {
                    episodes()
                }
            }
        }
    }
}
