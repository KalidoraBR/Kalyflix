package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.theme.novoButtonShape
import com.nuvio.tv.ui.theme.NovoTokens
import com.nuvio.tv.ui.theme.novoOr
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.nuvio.tv.ui.theme.LocalNovoLogoSizes
import com.nuvio.tv.core.tmdb.KfxArtChoices
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme

/** "Português (Brasil)", "Inglês", "Sem texto". */
private fun languageLabel(tag: String): String = when (tag) {
    "" -> "Sem texto"
    "cn" -> "Cantonês"
    else -> {
        val names = java.util.Locale.forLanguageTag("pt-BR")
        java.util.Locale.forLanguageTag(tag).getDisplayName(names).ifBlank { tag }.replaceFirstChar { it.titlecase(names) }
    }
}

private enum class KfxArtTab(val label: String) { POSTER("Pôster"), LOGO("Logo"), BACKDROP("Banner de fundo") }

/**
 * "Trocar arte": escolhe o poster, o logo ou o banner de fundo do titulo entre os do TMDB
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
    var tab by remember { mutableStateOf(KfxArtTab.POSTER) }
    val artVersion by KfxArt.version.collectAsState()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(meta.id) {
        choices = runCatching { loadChoices() }.getOrNull()
        loaded = true
    }
    val current = remember(tab, artVersion, meta.id) {
        when (tab) {
            KfxArtTab.POSTER -> KfxArt.poster(meta.id, meta.imdbId)
            KfxArtTab.LOGO -> KfxArt.logo(meta.id, meta.imdbId)
            KfxArtTab.BACKDROP -> KfxArt.backdrop(meta.id, meta.imdbId)
        }
    }
    // O idioma escolhido vale para as tres abas; null mostra todos, com o do app na frente.
    var language by remember { mutableStateOf<String?>(null) }
    val options = when (tab) {
        KfxArtTab.POSTER -> choices?.posters
        KfxArtTab.LOGO -> choices?.logos
        KfxArtTab.BACKDROP -> choices?.backdrops
    }.orEmpty()
    val languages = remember(options) { options.map { it.language }.distinct() }
    val chosenLanguage = language?.takeIf { it in languages }
    val list = remember(options, chosenLanguage) {
        options.filter { chosenLanguage == null || it.language == chosenLanguage }.map { it.url }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(tab, chosenLanguage) { listState.scrollToItem(0) }
    fun choose(url: String?) = when (tab) {
        KfxArtTab.POSTER -> KfxArt.setPoster(meta.id, meta.imdbId, url)
        KfxArtTab.LOGO -> KfxArt.setLogo(meta.id, meta.imdbId, url)
        KfxArtTab.BACKDROP -> KfxArt.setBackdrop(meta.id, meta.imdbId, url)
    }

    NuvioDialog(
        onDismiss = onDismiss,
        title = "Trocar arte",
        subtitle = meta.name,
        width = 1000.dp,
        usePlatformDefaultWidth = false
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (option in KfxArtTab.entries) {
                Button(
                    shape = novoButtonShape(),
                    onClick = { tab = option },
                    modifier = if (option == KfxArtTab.POSTER) Modifier.focusRequester(firstFocus) else Modifier,
                    colors = ButtonDefaults.colors(
                        containerColor = if (tab == option) Color.White else NuvioTheme.colors.BackgroundCard,
                        contentColor = if (tab == option) Color.Black else NuvioTheme.colors.TextPrimary
                    )
                ) { Text(option.label) }
            }
            Button(
                shape = novoButtonShape(),
                onClick = { choose(null) },
                enabled = current != null,
                colors = ButtonDefaults.colors(
                    containerColor = NuvioTheme.colors.BackgroundCard,
                    contentColor = NuvioTheme.colors.TextPrimary
                )
            ) { Text("Voltar ao original") }
        }
        LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
        if (tab == KfxArtTab.LOGO) LogoSizeRow(meta, artVersion)
        if (languages.size > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                items(listOf<String?>(null) + languages, key = { it ?: "todos" }) { option ->
                    Button(
                        shape = novoButtonShape(),
                        onClick = { language = option },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.colors(
                            containerColor = if (chosenLanguage == option) Color.White else NuvioTheme.colors.BackgroundCard,
                            contentColor = if (chosenLanguage == option) Color.Black else NuvioTheme.colors.TextPrimary
                        )
                    ) { Text(option?.let(::languageLabel) ?: "Todos os idiomas") }
                }
            }
        }
        when {
            !loaded -> Text("Carregando artes do TMDB…")
            list.isEmpty() -> Text(
                when (tab) {
                    KfxArtTab.POSTER -> "O TMDB não tem pôsteres para este título."
                    KfxArtTab.LOGO -> "O TMDB não tem logos para este título."
                    KfxArtTab.BACKDROP -> "O TMDB não tem banners para este título."
                }
            )
            else -> {
                val logoTab = tab == KfxArtTab.LOGO
                val h = when (tab) { KfxArtTab.POSTER -> 216.dp; KfxArtTab.LOGO -> 140.dp; KfxArtTab.BACKDROP -> 180.dp }
                val w = when (tab) { KfxArtTab.POSTER -> 144.dp; KfxArtTab.LOGO -> 300.dp; KfxArtTab.BACKDROP -> 320.dp }
                LazyRow(
                    state = listState,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp),
                    modifier = Modifier.fillMaxWidth().height(h + 40.dp)
                ) {
                    itemsIndexed(list, key = { _, url -> url }) { _, url ->
                        val selected = url == current
                        Card(
                            onClick = { choose(url) },
                            modifier = Modifier.width(w).height(h),
                            shape = CardDefaults.shape(novoOr(NovoTokens.shape, RoundedCornerShape(12.dp))),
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
                                    // Na lista basta a versao pequena; a grande so baixa na escolhida.
                                    model = url.replace("/t/p/w1280/", "/t/p/w500/"),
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

/** O tamanho do logo so deste titulo, com o resultado ao lado. Sem escolha, vale o geral dos Ajustes. */
@Composable
private fun LogoSizeRow(meta: Meta, artVersion: Int) {
    val general = LocalNovoLogoSizes.current.title
    val own = remember(meta.id, artVersion) { KfxArt.logoSize(meta.id, meta.imdbId) }
    val size = own ?: general
    val logo = KfxArt.shownLogo(meta.logo, meta.id, meta.imdbId)
    Row(
        modifier = Modifier.fillMaxWidth().height(100.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (own == null) "Tamanho: $size% (geral)" else "Tamanho: $size%", modifier = Modifier.width(180.dp))
        // Desligar o botao em foco jogaria o foco para outro lugar: no limite ele so nao faz nada.
        SizeButton("\u2212") { KfxArt.setLogoSize(meta.id, meta.imdbId, size - 10) }
        SizeButton("+") { KfxArt.setLogoSize(meta.id, meta.imdbId, size + 10) }
        SizeButton("Usar tamanho geral") { if (own != null) KfxArt.setLogoSize(meta.id, meta.imdbId, null) }
        Box(Modifier.weight(1f).height(100.dp), contentAlignment = Alignment.Center) {
            if (!logo.isNullOrBlank()) {
                AsyncImage(
                    model = logo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.width(193.dp * (size / 100f)).height(66.dp * (size / 100f))
                )
            }
        }
    }
}

@Composable
private fun SizeButton(text: String, onClick: () -> Unit) {
    Button(
        shape = novoButtonShape(),
        onClick = onClick,
        colors = ButtonDefaults.colors(
            containerColor = NuvioTheme.colors.BackgroundCard,
            contentColor = NuvioTheme.colors.TextPrimary
        )
    ) { Text(text) }
}
