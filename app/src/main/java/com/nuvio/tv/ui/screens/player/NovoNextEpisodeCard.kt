package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

// KALYFLIX: o cartao do proximo episodio do Legacy (posplay.c), na mesma escala dos controles:
// medidas de 1920x1080 divididas por 2, com 10% a mais.
private val CardWidth = 528.dp
private val CardHeight = 134.dp
private val CardPadding = 13.dp
private val ThumbWidth = 185.dp
private val ThumbHeight = 104.dp
private val ButtonHeight = 33.dp
private val CardShape = RoundedCornerShape(17.dp)
private val ButtonShape = RoundedCornerShape(ButtonHeight / 2)
private val CardText = Color(0xFFF3F2EF)
private val CardFill = Color(0xD915161A)

/** Distancia do fundo da tela com os controles escondidos. */
internal val NovoNextCardBottom = 59.dp

/** Contagem do Legacy, em segundos, quando o proximo episodio toca sozinho. */
internal const val NOVO_NEXT_EPISODE_COUNTDOWN_SECONDS = 5

private const val SYNOPSIS_PAUSE_MS = 2_500L
private const val SYNOPSIS_DP_PER_SECOND = 12f

/**
 * Entrada e saida do layout Novo: a opacidade entra em cada desenho, sem passar por uma camada do
 * tamanho da tela, que e o que pesa numa TV fraca com o video por baixo.
 */
@Composable
internal fun NovoFade(
    visible: Boolean,
    durationMs: Int,
    modifier: Modifier = Modifier,
    riseDp: Float = 0f,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = EnterTransition.None,
        exit = ExitTransition.None,
        modifier = modifier
    ) {
        val shown = transition.animateFloat({ tween(durationMs) }, label = "novoFade") { state ->
            if (state == EnterExitState.Visible) 1f else 0f
        }
        Box(
            Modifier.graphicsLayer {
                alpha = shown.value
                translationY = (1f - shown.value) * riseDp * density
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        ) { content() }
    }
}

/** O escuro atras do cartao, na largura da tela. */
@Composable
internal fun NovoNextEpisodeShade(visible: Boolean, modifier: Modifier = Modifier) {
    NovoFade(visible = visible, durationMs = 240, modifier = modifier) {
        val brush = remember { Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))) }
        Box(Modifier.fillMaxWidth().height(242.dp).background(brush))
    }
}

/**
 * "A seguir": o foco nasce em "Ficar nos creditos"; ao lado, "Assistir agora" enche enquanto a
 * contagem anda. BAIXO tira o cartao e devolve os controles, Voltar so tira.
 */
@Composable
internal fun NovoNextEpisodeCard(
    mode: PostPlayMode?,
    controlsVisible: Boolean,
    blurUnwatchedEpisodes: Boolean,
    firstFocusRequester: FocusRequester,
    progressBarFocusRequester: FocusRequester,
    onPlayNext: () -> Unit,
    onStay: () -> Unit,
    onDown: () -> Unit,
    onContinueStillWatching: () -> Unit,
    onDismissStillWatching: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Na saida o modo ja e nulo: o cartao some com o que mostrava.
    var last by remember { mutableStateOf(mode) }
    if (mode != null && mode != last) last = mode

    NovoFade(visible = mode != null, durationMs = 240, riseDp = 10f, modifier = modifier) {
        last?.let { shown ->
            CardBody(
                mode = shown,
                leaving = mode == null,
                controlsVisible = controlsVisible,
                blurUnwatchedEpisodes = blurUnwatchedEpisodes,
                firstFocusRequester = firstFocusRequester,
                progressBarFocusRequester = progressBarFocusRequester,
                onPlayNext = onPlayNext,
                onStay = onStay,
                onDown = onDown,
                onContinueStillWatching = onContinueStillWatching,
                onDismissStillWatching = onDismissStillWatching
            )
        }
    }
}

@Composable
private fun CardBody(
    mode: PostPlayMode,
    leaving: Boolean,
    controlsVisible: Boolean,
    blurUnwatchedEpisodes: Boolean,
    firstFocusRequester: FocusRequester,
    progressBarFocusRequester: FocusRequester,
    onPlayNext: () -> Unit,
    onStay: () -> Unit,
    onDown: () -> Unit,
    onContinueStillWatching: () -> Unit,
    onDismissStillWatching: () -> Unit
) {
    val context = LocalContext.current
    val episode = mode.nextEpisode
    val asking = mode is PostPlayMode.StillWatching
    val auto = mode as? PostPlayMode.AutoPlay
    val secondFocusRequester = remember { FocusRequester() }
    var placed by remember(asking, controlsVisible) { mutableStateOf(false) }

    val heading = stringResource(if (asking) R.string.still_watching_title else R.string.novo_next_up)
    val kicker = if (episode.isOtherType) heading else "$heading  \u00B7  T${episode.season} \u00B7 E${episode.episode}"

    Row(
        modifier = Modifier
            .width(CardWidth)
            .height(CardHeight)
            .clip(CardShape)
            .background(CardFill)
            .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                when (native.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> Unit
                    else -> return@onPreviewKeyEvent false
                }
                // Soltar a seta tambem para aqui: no player ela confirmaria um avanco.
                if (native.action != KeyEvent.ACTION_DOWN || leaving) return@onPreviewKeyEvent true
                runCatching {
                    when (native.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> firstFocusRequester.requestFocus()
                        KeyEvent.KEYCODE_DPAD_RIGHT -> secondFocusRequester.requestFocus()
                        else -> if (controlsVisible) {
                            progressBarFocusRequester.requestFocus()
                        } else if (!asking) {
                            onDown()
                        }
                    }
                }
                true
            }
            .padding(CardPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NextEpisodeThumbnail(
            thumbnail = episode.thumbnail,
            contentDescription = stringResource(R.string.cd_next_episode_thumbnail),
            blurred = blurUnwatchedEpisodes,
            modifier = Modifier
                .size(ThumbWidth, ThumbHeight)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF1A1B20)),
            shade = false
        )
        Spacer(Modifier.width(CardPadding))
        Column(Modifier.weight(1f).height(CardHeight - CardPadding * 2)) {
            Text(
                text = kicker.uppercase(),
                color = CardText.copy(alpha = 0.72f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (episode.isOtherType) episode.title else episode.title.localizeEpisodeTitle(context),
                color = CardText,
                fontSize = 15.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
            episode.overview?.takeIf { it.isNotBlank() }?.let { Synopsis(it) }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                CardButton(
                    text = stringResource(if (asking) R.string.still_watching_continue else R.string.novo_stay_in_credits),
                    onClick = { if (!leaving) (if (asking) onContinueStillWatching else onStay)() },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(firstFocusRequester)
                        .onPlaced {
                            if (!placed && (asking || !controlsVisible)) {
                                placed = true
                                runCatching { firstFocusRequester.requestFocus() }
                            }
                        }
                )
                val countdown = when (mode) {
                    is PostPlayMode.AutoPlay -> mode.countdownSec
                    is PostPlayMode.StillWatching -> mode.countdownSec
                }
                val label = when {
                    asking -> stringResource(R.string.still_watching_exit)
                    auto?.searching == true -> stringResource(R.string.next_episode_finding_source)
                    else -> stringResource(R.string.novo_watch_now)
                }
                CardButton(
                    text = if (countdown != null) "$label \u00B7 $countdown" else label,
                    countdownSec = countdown,
                    onClick = { if (!leaving) (if (asking) onDismissStillWatching else onPlayNext)() },
                    modifier = Modifier.weight(1f).focusRequester(secondFocusRequester)
                )
            }
        }
    }
}

/** Duas linhas; o texto maior sobe devagar dentro delas, para e volta ao comeco. */
@Composable
private fun Synopsis(text: String) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current.density
    LaunchedEffect(text, scroll.maxValue) {
        val distance = scroll.maxValue
        if (distance <= 0 || distance == Int.MAX_VALUE) return@LaunchedEffect
        val duration = (distance / (SYNOPSIS_DP_PER_SECOND * density) * 1000f).toInt().coerceAtLeast(300)
        while (isActive) {
            delay(SYNOPSIS_PAUSE_MS)
            scroll.animateScrollTo(distance, tween(duration, easing = LinearEasing))
            delay(SYNOPSIS_PAUSE_MS)
            scroll.animateScrollTo(0, tween(600))
        }
    }
    Box(
        Modifier
            .padding(top = 3.dp)
            .heightIn(max = with(LocalDensity.current) { 30.sp.toDp() })
            .verticalScroll(scroll, enabled = false)
    ) {
        Text(
            text = text,
            color = CardText.copy(alpha = 0.70f),
            fontSize = 11.sp,
            lineHeight = 15.sp
        )
    }
}

/** Cheio no foco, contornado fora dele; com contagem, o fundo enche da esquerda para a direita. */
@Composable
private fun CardButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    countdownSec: Int? = null
) {
    var focused by remember { mutableStateOf(false) }
    val filled = remember { Animatable(0f) }
    var total by remember { mutableStateOf(0) }
    LaunchedEffect(countdownSec) {
        if (countdownSec == null) {
            total = 0
            filled.snapTo(0f)
        } else {
            total = maxOf(total, countdownSec)
            filled.animateTo((total - countdownSec + 1f) / total, tween(1_000, easing = LinearEasing))
        }
    }
    Box(
        modifier = modifier
            .height(ButtonHeight)
            .onFocusChanged { focused = it.isFocused }
            .clip(ButtonShape)
            .then(if (focused) Modifier.background(NovoTokens.focus) else Modifier.border(1.dp, Color.White.copy(alpha = 0.55f), ButtonShape))
            .drawBehind {
                if (!focused && filled.value > 0f) {
                    drawRect(Color.White.copy(alpha = 0.22f), size = Size(size.width * filled.value, size.height))
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (focused) NovoTokens.ink else CardText,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
