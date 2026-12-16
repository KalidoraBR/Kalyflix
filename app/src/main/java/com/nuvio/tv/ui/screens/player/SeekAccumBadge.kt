package com.nuvio.tv.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Kalyflix: soma dos avancos/retrocessos feitos com as setas enquanto os
 * controles estao escondidos. Cada toque soma ao numero que ainda esta na tela
 * ("+10", "+20", "+30"...); trocar de direcao recomeca do zero. Some 1,4 s
 * depois do ultimo toque. Igual ao Legacy Kalidora.
 */
class SeekAccumState {
    var totalMs by mutableLongStateOf(0L)
        private set
    var stamp by mutableLongStateOf(0L)
        private set
    var visible by mutableStateOf(false)
        internal set

    fun add(deltaMs: Long) {
        if (deltaMs == 0L) return
        val sameDirection = visible && totalMs != 0L && (totalMs > 0) == (deltaMs > 0)
        totalMs = if (sameDirection) totalMs + deltaMs else deltaMs
        stamp = System.nanoTime()
        visible = true
    }
}

private fun seekAccumLabel(ms: Long): String {
    val sign = if (ms < 0) "-" else "+"
    val totalSec = abs(ms) / 1000L
    return if (totalSec < 60) {
        "$sign$totalSec"
    } else {
        val m = totalSec / 60
        val s = totalSec % 60
        "$sign${m}:${s.toString().padStart(2, '0')}"
    }
}

@Composable
fun SeekAccumBadge(
    state: SeekAccumState,
    hidden: Boolean,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(state.stamp) {
        if (state.stamp == 0L) return@LaunchedEffect
        delay(1400)
        state.visible = false
    }
    LaunchedEffect(hidden) {
        if (hidden) state.visible = false
    }
    val forward = state.totalMs >= 0
    Box(modifier = modifier) {
        AnimatedVisibility(
            visible = state.visible && !hidden && abs(state.totalMs) >= 500L,
            enter = fadeIn(tween(90)),
            exit = fadeOut(tween(300)),
            modifier = Modifier
                .align(if (forward) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 96.dp)
        ) {
            Text(
                text = seekAccumLabel(state.totalMs),
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.95f),
                    fontSize = 52.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.55f),
                        offset = Offset(3f, 4f),
                        blurRadius = 8f
                    )
                )
            )
        }
    }
}
