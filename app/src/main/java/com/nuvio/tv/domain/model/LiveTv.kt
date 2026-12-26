package com.nuvio.tv.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

// KALYFLIX: as regras da guia "TV ao vivo". Um catalogo e de canais pelo tipo que o add-on declara.
// "tv" tambem e usado por alguns add-ons como sinonimo de serie: esses so conhecem ids de titulo
// (tt, tmdb...) e continuam na tela inicial.

private val LIVE_CATALOG_TYPES = setOf("tv", "channel", "channels", "live", "iptv")
private val TITLE_ID_PREFIXES = setOf("tt", "tmdb", "tmdb:", "tvdb", "tvdb:", "kitsu", "kitsu:", "mal", "mal:", "anilist", "anilist:")

/** Tipo com que o player reconhece um canal, seja qual for o tipo que o add-on usa. */
const val LIVE_PLAYBACK_TYPE = "channel"

/** Um canal. A chave nao leva o endereco do add-on, que muda quando ele e reconfigurado. */
@Immutable
@Serializable
data class LiveChannel(
    val id: String,
    val type: String,
    val name: String,
    val logo: String? = null,
    val group: String? = null,
    val addonBaseUrl: String,
    val addonName: String,
    /** O codigo do canal na programacao da propria lista. */
    val epgId: String? = null
) {
    val key: String get() = "$type|$id"
}

/** Uma linha da coluna da esquerda: um catalogo de canais, ou um genero dele. */
@Immutable
data class LiveCategory(
    val key: String,
    val title: String,
    /** Nome do catalogo, quando o add-on tem mais de um e os generos poderiam se confundir. */
    val subtitle: String?,
    val addonBaseUrl: String,
    val addonId: String,
    val addonName: String,
    val catalogId: String,
    val catalogName: String,
    val type: String,
    val extraArgs: Map<String, String>,
    val supportsSkip: Boolean,
    val skipStep: Int,
    val isGenre: Boolean
)

@Immutable
data class LiveSource(val addonBaseUrl: String, val name: String, val categories: List<LiveCategory>)

@Immutable
data class LiveSection(val title: String?, val channels: List<LiveChannel>)

fun Addon.isLiveCatalog(catalog: CatalogDescriptor): Boolean {
    val type = catalog.apiType.lowercase()
    if (type !in LIVE_CATALOG_TYPES) return false
    if (type != "tv") return true
    return idPrefixes.isEmpty() || idPrefixes.any { it.trim().lowercase() !in TITLE_ID_PREFIXES }
}

/** O add-on sem os catalogos de canais, que moram na guia e nao na tela inicial. */
fun Addon.withoutLiveCatalogs(): Addon =
    if (catalogs.none { isLiveCatalog(it) }) this else copy(catalogs = catalogs.filterNot { isLiveCatalog(it) })

/** As categorias na ordem do add-on. */
fun Addon.liveCategories(): List<LiveCategory> {
    val live = catalogs.filter { isLiveCatalog(it) && !it.isSearchOnlyCatalog() }
    return live.flatMap { catalog ->
        val defaults = catalog.requiredExtraDefaults()
        val defaultNames = defaults.keys.map { it.lowercase() }
        val required = (catalog.extra.filter { it.isRequired }.map { it.name } + catalog.extraRequired)
            .map { it.trim().lowercase() }
            .toSet()
        val genreExtra = catalog.extra.firstOrNull { it.name.trim().equals("genre", true) && !it.options.isNullOrEmpty() }
        val unanswered = required.filter { it.isNotEmpty() && it != "skip" && it !in defaultNames }
        // Um extra obrigatorio que nao sabemos preencher: o add-on recusaria o pedido.
        if (unanswered.any { it != "genre" } || ("genre" in unanswered && genreExtra == null)) return@flatMap emptyList()

        val catalogName = catalog.name.trim().ifBlank { displayName }
        fun category(title: String, subtitle: String?, args: Map<String, String>, isGenre: Boolean) = LiveCategory(
            key = listOf(baseUrl, catalog.apiType, catalog.id, if (isGenre) title else "").joinToString("|"),
            title = title,
            subtitle = subtitle,
            addonBaseUrl = baseUrl,
            addonId = id,
            addonName = displayName,
            catalogId = catalog.id,
            catalogName = catalogName,
            type = catalog.apiType,
            extraArgs = args,
            supportsSkip = catalog.supportsExtra("skip"),
            skipStep = catalog.skipStep(),
            isGenre = isGenre
        )
        buildList {
            if ("genre" !in required) add(category(catalogName, null, defaults, isGenre = false))
            genreExtra?.options.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach { genre ->
                val args = defaults.filterKeys { !it.equals("genre", true) } + (genreExtra!!.name.trim() to genre)
                add(category(genre, catalogName.takeIf { live.size > 1 }, args, isGenre = true))
            }
        }
    }.distinctBy { it.key }
}

fun MetaPreview.toLiveChannel(category: LiveCategory): LiveChannel = LiveChannel(
    id = id,
    type = rawType.trim().takeIf { it.lowercase() in LIVE_CATALOG_TYPES } ?: category.type,
    name = name.trim(),
    logo = listOf(logo, poster, background).firstOrNull { !it.isNullOrBlank() },
    group = genres.firstOrNull { it.isNotBlank() }?.trim(),
    addonBaseUrl = category.addonBaseUrl,
    addonName = category.addonName
)

/**
 * Um catalogo sem generos declarados ainda pode dizer o grupo de cada canal: ai a lista vem separada
 * por grupo, na ordem em que eles aparecem. Quando quase todo canal tem um grupo so seu, fica inteira.
 */
fun liveSections(channels: List<LiveChannel>, splitByGroup: Boolean): List<LiveSection> {
    if (channels.isEmpty()) return emptyList()
    val whole = listOf(LiveSection(null, channels))
    if (!splitByGroup) return whole
    val groups = channels.groupBy { it.group }
    if (groups.size < 2 || groups.size * 2 > channels.size) return whole
    val (named, loose) = groups.entries.partition { it.key != null }
    return (named + loose).map { LiveSection(it.key, it.value) }
}

/** O canal [steps] posicoes adiante, dando a volta na lista. */
fun liveZapTarget(channels: List<LiveChannel>, currentKey: String, steps: Int): LiveChannel? {
    if (channels.isEmpty()) return null
    val index = channels.indexOfFirst { it.key == currentKey }
    if (index < 0) return if (steps >= 0) channels.first() else channels.last()
    return channels[Math.floorMod(index + steps, channels.size)]
}

/** Posicao do canal na grade, contando os titulos das secoes; -1 se nao esta nela. */
fun liveGridIndex(sections: List<LiveSection>, channelKey: String): Int {
    var offset = 0
    sections.forEach { section ->
        if (section.title != null || sections.size > 1) offset++
        val index = section.channels.indexOfFirst { it.key == channelKey }
        if (index >= 0) return offset + index
        offset += section.channels.size
    }
    return -1
}

private val DIACRITICS = Regex("\\p{Mn}+")

/** O texto como a busca compara: sem acentos e sem diferenca entre maiusculas e minusculas. */
fun liveSearchText(text: String): String =
    java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(java.util.Locale.ROOT).trim()

/** Os canais que tem todas as palavras de [query]; [text] devolve o nome ja preparado de cada um. */
fun liveSearch(channels: List<LiveChannel>, query: String, text: (LiveChannel) -> String = { liveSearchText(it.name) }): List<LiveChannel> {
    val words = liveSearchText(query).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return channels
    return channels.filter { channel -> text(channel).let { name -> words.all { it in name } } }
}

/** As categorias que juntas trazem todos os canais do add-on: os generos so entram quando nao ha lista inteira. */
fun LiveSource.wholeCategories(): List<LiveCategory> = categories
    .groupBy { it.type to it.catalogId }.values
    .flatMap { group -> group.filterNot { it.isGenre }.ifEmpty { group } }
