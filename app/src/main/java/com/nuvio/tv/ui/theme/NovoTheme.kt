package com.nuvio.tv.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// KALYFLIX: design system "Novo", o visual do layout Piloto (o mesmo do Legacy Kalidora, nlui.h).
//   1. fundo preto; a arte so no canto de cima a direita, sumindo no preto;
//   2. o foco e uma superficie branca com texto escuro;
//   3. escolhido sem foco = cinza; progresso e sublinha = vermelho;
//   4. canto pequeno (4 px na tela de 1080p), sem vidro e sem contorno colorido.
// As telas perguntam LocalNovoLayout.current e tiram daqui cor, canto e foco.
val LocalNovoLayout = staticCompositionLocalOf { false }

object NovoTokens {
    val corner = 2.dp
    /** Fontes e Episodios dentro do player: cantos arredondados. */
    val panelCorner = 7.dp
    val shape = RoundedCornerShape(corner)
    val panelShape = RoundedCornerShape(panelCorner)

    val background = Color.Black
    val focus = Color.White
    val ink = Color(0xFF121212)
    val inkSecondary = Color(0xFF545454)
    val inkBorder = Color(0xFFB5B5B5)
    val text = Color(0xFFEBEBEB)
    val textSecondary = Color(0xFFA5A5A5)
    val chosen = Color(0xFF2B2B2B)
    val box = Color(0xFF181818)
    val pill = Color(0xE64A4A4A)
    /** Cartao de fonte: cinza, e no foco um cinza mais claro com contorno branco. */
    val sourceCard = Color(0xFF191919)
    val sourceCardFocused = Color(0xFF2A2A2A)
    val accent = Color(0xFFE50914)

    /** Cor do texto sobre uma superficie que pode estar em foco. */
    fun content(focused: Boolean): Color = if (focused) ink else text
    fun contentSecondary(focused: Boolean): Color = if (focused) inkSecondary else textSecondary

    val palette = ThemeColorPalette(
        secondary = Color.White,
        secondaryVariant = Color(0xFFD9D9D9),
        onSecondary = ink,
        onSecondaryVariant = ink,
        focusRing = Color.White,
        focusBackground = chosen,
        background = Color.Black,
        backgroundElevated = Color(0xFF101010),
        backgroundCard = box,
        surface = Color(0xFF141414),
        surfaceVariant = Color(0xFF232323),
        panel = Color(0xFF101010),
        field = box,
        menu = box,
        modal = box
    )

    internal val radii = NuvioRadii.tokens.copy(
        xxs = 1.dp, xs = corner, sm = corner, md = corner, lg = corner,
        xl = corner, xxl = corner, panel = corner
    )
    internal val shapes = NuvioShapes.tokens.copy(
        posterCard = shape, backdropCard = shape, collectionCard = shape, button = shape,
        iconButton = shape, badge = shape, dialog = shape, sidePanel = shape,
        sidebar = shape, navItem = shape, field = shape, menu = shape
    )
    internal val components = NuvioComponents.tokens.run {
        copy(
            posterCard = posterCard.copy(cornerRadius = corner),
            backdropCard = backdropCard.copy(cornerRadius = corner),
            collectionCard = collectionCard.copy(cornerRadius = corner),
            continueWatchingCard = continueWatchingCard.copy(cornerRadius = corner),
            episodeCard = episodeCard.copy(cornerRadius = corner),
            sidebar = sidebar.copy(panelRadius = corner),
            dialog = dialog.copy(cornerRadius = corner),
            sidePanel = sidePanel.copy(cornerRadius = corner),
            settings = settings.copy(containerRadius = corner, secondaryCardRadius = corner),
            skeletonCornerRadius = corner
        )
    }
}

private val novoInkColors by lazy { NuvioColorScheme(palette = NovoTokens.palette, ink = true) }

/**
 * Conteudo de um cartao que fica branco no foco. No layout Novo, com [focused], o que estiver dentro
 * le as cores escuras de [NuvioTheme.colors]; nos outros layouts nao muda nada.
 */
@Composable
fun NovoFocusInk(focused: Boolean, content: @Composable () -> Unit) {
    val colors = if (focused && LocalNovoLayout.current) novoInkColors else LocalNuvioColors.current
    CompositionLocalProvider(LocalNuvioColors provides colors, content = content)
}

/** Sublinha vermelha do escolhido, [offset] abaixo do elemento e com a largura dele. */
fun Modifier.novoUnderline(offset: Dp, color: Color = NovoTokens.accent, thickness: Dp = 2.dp): Modifier =
    drawBehind {
        drawRect(
            color = color,
            topLeft = Offset(0f, size.height + offset.toPx()),
            size = Size(size.width, thickness.toPx())
        )
    }

/** [novo] no layout Novo, [other] nos demais. */
@Composable
@ReadOnlyComposable
fun <T> novoOr(novo: T, other: T): T = if (LocalNovoLayout.current) novo else other

/** Qual conjunto de medidas o app usa agora. So o [NuvioTheme] escreve aqui. */
internal object NuvioActiveDesign {
    var novo by mutableStateOf(false)
}
