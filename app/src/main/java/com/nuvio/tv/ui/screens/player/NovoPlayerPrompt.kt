package com.nuvio.tv.ui.screens.player

import androidx.annotation.RawRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.util.rememberRawSvgPainter

/** Espaco entre dois avisos lado a lado. */
internal val NovoPromptGap = 10.dp
private val PromptHeight = 42.dp
private val PromptIconSize = 18.dp

/**
 * KALYFLIX: o desenho unico dos avisos que ficam em cima da barra: pular resumo, abertura ou
 * encerramento e marcar minutagem. [progress] enche o fundo enquanto a contagem anda.
 */
@Composable
internal fun NovoPlayerPrompt(
    @RawRes icon: Int,
    text: String,
    focused: Boolean,
    modifier: Modifier = Modifier,
    progress: () -> Float = { 0f }
) {
    val ink = if (focused) NovoTokens.ink else Color.White
    Row(
        modifier = modifier
            .height(PromptHeight)
            .clip(NovoTokens.playerShape)
            .background(if (focused) NovoTokens.focus else NovoTokens.pill)
            .drawBehind {
                val filled = progress().coerceIn(0f, 1f)
                if (filled > 0f) drawRect(ink.copy(alpha = 0.16f), size = Size(size.width * filled, size.height))
            }
            .padding(horizontal = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = rememberRawSvgPainter(icon, PromptIconSize),
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(PromptIconSize)
        )
        Text(text = text, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
