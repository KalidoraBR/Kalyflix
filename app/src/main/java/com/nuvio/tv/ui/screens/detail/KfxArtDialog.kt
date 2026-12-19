package com.nuvio.tv.ui.screens.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.poster.KfxArt
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/** Kalyflix (18/12): opcoes de arte do TMDB para um titulo. */
data class KfxArtChoices(val posters: List<String>, val logos: List<String>)

/**
 * "Trocar arte": escolhe o poster ou o logo do titulo entre os do TMDB
 * (portugues primeiro). Vale so nesta TV, em todas as telas (KfxArt).
 */
@Composable
internal fun KfxArtDialog(
    meta: Meta,
    loadChoices: suspend () -> KfxArtChoices?,
    onDismiss: () -> Unit
) {
    var choices by remember { mutableStateOf<KfxArtChoices?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var logoTab by remember { mutableStateOf(false) }
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(meta.id) {
        choices = runCatching { loadChoices() }.getOrNull()
        loaded = true
    }
    val current = if (logoTab) KfxArt.logo(meta.id, meta.imdbId) else KfxArt.poster(meta.id, meta.imdbId)
    val list = (if (logoTab) choices?.logos else choices?.posters).orEmpty()

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Trocar arte",
        subtitle = meta.name,
        width = 1000.dp,
        usePlatformDefaultWidth = false
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (tab in listOf(false, true)) {
                Button(
                    onClick = { logoTab = tab },
                    modifier = if (!tab) Modifier.focusRequester(firstFocus) else Modifier,
                    colors = ButtonDefaults.colors(
                        containerColor = if (logoTab == tab) Color.White else NuvioTheme.colors.BackgroundCard,
                        contentColor = if (logoTab == tab) Color.Black else NuvioTheme.colors.TextPrimary
                    )
                ) { Text(if (tab) "Logo" else "Pôster") }
            }
            Button(
                onClick = {
                    if (logoTab) KfxArt.setLogo(meta.id, meta.imdbId, null)
                    else KfxArt.setPoster(meta.id, meta.imdbId, null)
                },
                enabled = current != null,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Voltar ao original") }
        }
        LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
        when {
            !loaded -> Text("Carregando artes do TMDB…")
            list.isEmpty() -> Text(if (logoTab) "O TMDB não tem logos para este título." else "O TMDB não tem pôsteres para este título.")
            else -> {
                val h = if (logoTab) 140.dp else 300.dp
                val w = if (logoTab) 300.dp else 200.dp
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp),
                    modifier = Modifier.fillMaxWidth().height(h + 40.dp)
                ) {
                    itemsIndexed(list, key = { _, url -> url }) { _, url ->
                        val selected = url == current
                        Card(
                            onClick = {
                                if (logoTab) KfxArt.setLogo(meta.id, meta.imdbId, url)
                                else KfxArt.setPoster(meta.id, meta.imdbId, url)
                            },
                            modifier = Modifier.width(w).height(h),
                            shape = CardDefaults.shape(RoundedCornerShape(12.dp)),
                            colors = CardDefaults.colors(
                                containerColor = if (logoTab) Color(0xFF2A2D33) else NuvioTheme.colors.BackgroundCard
                            ),
                            border = CardDefaults.border(
                                border = if (selected) androidx.tv.material3.Border(
                                    androidx.compose.foundation.BorderStroke(3.dp, Color(0xFF6B5CED))
                                ) else androidx.tv.material3.Border.None
                            )
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                AsyncImage(
                                    model = url,
                                    contentDescription = null,
                                    contentScale = if (logoTab) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().padding(if (logoTab) 12.dp else 0.dp)
                                )
                                if (selected) Text(
                                    "Em uso",
                                    color = Color.White,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
