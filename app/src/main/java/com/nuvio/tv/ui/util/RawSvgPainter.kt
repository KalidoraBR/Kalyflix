package com.nuvio.tv.ui.util

import android.content.Context
import androidx.annotation.RawRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.Image
import coil3.SingletonImageLoader
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.crossfade
import coil3.toBitmap
import java.util.concurrent.ConcurrentHashMap

// KALYFLIX: os icones ja desenhados ficam prontos. Sem isto cada abertura dos controles do player
// refazia um pedido por icone, e eles entravam atrasados no meio da animacao.
private val readyIcons = ConcurrentHashMap<Pair<Int, Int>, ImageBitmap>()

private fun iconRequest(context: Context, @RawRes icon: Int, sizePx: Int): ImageRequest =
    ImageRequest.Builder(context)
        .data(icon)
        .size(sizePx)
        .crossfade(false)
        .build()

private fun keepIcon(icon: Int, sizePx: Int, image: Image) {
    runCatching { readyIcons[icon to sizePx] = image.toBitmap().asImageBitmap() }
}

/** Deixa os icones prontos antes de aparecerem pela primeira vez. */
internal suspend fun preloadRawSvg(context: Context, icons: List<Int>, sizePx: Int) {
    val loader = SingletonImageLoader.get(context)
    for (icon in icons) {
        if (readyIcons.containsKey(icon to sizePx)) continue
        (loader.execute(iconRequest(context, icon, sizePx)) as? SuccessResult)?.let { keepIcon(icon, sizePx, it.image) }
    }
}

/**
 * Loads a raw resource (typically an SVG) as a [Painter], rasterised at [targetSize].
 * The default of 24.dp equals `NuvioTheme.spacing.xl`.
 */
@Composable
internal fun rememberRawSvgPainter(
    @RawRes rawIconRes: Int,
    targetSize: Dp = 24.dp
): Painter {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = with(density) { targetSize.roundToPx() }
    // Decidido na primeira vez: o icone nao troca de desenhista enquanto esta na tela.
    val ready = remember(rawIconRes, sizePx) { readyIcons[rawIconRes to sizePx]?.let { BitmapPainter(it) } }
    if (ready != null) return ready
    val request = remember(rawIconRes, context, sizePx) { iconRequest(context, rawIconRes, sizePx) }
    return rememberAsyncImagePainter(
        model = request,
        onSuccess = { keepIcon(rawIconRes, sizePx, it.result.image) }
    )
}
