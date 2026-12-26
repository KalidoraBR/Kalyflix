package com.nuvio.tv.ui.theme

import androidx.tv.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// KALYFLIX: design system "Novo", o visual do layout Piloto (o mesmo do Legacy Kalidora, nlui.h).
//   1. fundo preto; a arte so no canto de cima a direita, sumindo no preto;
//   2. o foco e uma superficie branca com texto escuro;
//   3. escolhido sem foco = cinza; progresso e sublinha = vermelho;
//   4. cantos retos (4 px na tela de 1080p), menos no player, que e arredondado;
//   5. os Ajustes ficam com o visual padrao do Nuvio ([NuvioSettingsTheme]).
// As telas perguntam LocalNovoLayout.current e tiram daqui cor, canto e foco.
val LocalNovoLayout = staticCompositionLocalOf { false }

/** Tamanho do logo em cada tela, em porcentagem (Ajustes > Layout). */
data class NovoLogoSizes(val home: Int = 100, val title: Int = 100, val episodes: Int = 100)

val LocalNovoLogoSizes = staticCompositionLocalOf { NovoLogoSizes() }

object NovoTokens {
    /** Cartoes, botoes e linhas de menu. */
    val corner = 2.dp
    val shape = RoundedCornerShape(corner)

    /** So no player: linhas de menu, paineis e celulas arredondados. */
    val playerShape = RoundedCornerShape(12.dp)
    val playerPanelShape = RoundedCornerShape(16.dp)
    val playerSmallShape = RoundedCornerShape(7.dp)
    internal val playerRadii = NuvioRadii.tokens.copy(
        xxs = 3.dp, xs = 7.dp, sm = 7.dp, md = 12.dp, lg = 12.dp, xl = 16.dp, xxl = 16.dp, panel = 16.dp
    )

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

    /** Ajustes: a tela do Nuvio, com o preto e o vermelho do tema. */
    val settingsPalette = palette.copy(
        secondary = accent, secondaryVariant = Color(0xFFB20710), onSecondary = Color.White, onSecondaryVariant = Color.White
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

/** Escolhido nos menus do player: cinza no layout Novo, para o branco ficar so no foco. */
val novoMenuChosen: Color
    @Composable @ReadOnlyComposable get() = novoOr(NovoTokens.chosen, NuvioTheme.colors.Secondary)
val novoMenuInk: Color
    @Composable @ReadOnlyComposable get() = novoOr(Color.White, NuvioTheme.colors.OnSecondary)

/** Cantos usados nas telas do player. */
val playerRadii: NuvioRadiusTokens
    get() = if (NuvioActiveDesign.novo) NovoTokens.playerRadii else NuvioRadii.tokens

/** Qual conjunto de medidas o app usa agora. So o tema escreve aqui. */
internal object NuvioActiveDesign {
    var layoutNovo by mutableStateOf(false)
    var settingsScreens by mutableIntStateOf(0)
    val novo: Boolean get() = layoutNovo && settingsScreens == 0
}

/** Botao de menu: reto no layout Novo, a pilula padrao nos demais. */
@Composable
@ReadOnlyComposable
fun novoButtonShape() = if (LocalNovoLayout.current) ButtonDefaults.shape(NovoTokens.shape) else ButtonDefaults.shape()
