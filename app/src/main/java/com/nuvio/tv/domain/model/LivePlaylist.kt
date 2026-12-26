package com.nuvio.tv.domain.model

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.serialization.Serializable
import java.io.BufferedReader
import java.io.Reader
import java.net.URI
import java.net.URLEncoder

// KALYFLIX: a lista de IPTV da propria pessoa, por link M3U ou por conta Xtream. O endereco e a senha
// valem como a assinatura dela: ficam so neste aparelho e nunca vao para o registro (log).

@Serializable
enum class LivePlaylistKind { M3U, XTREAM }

@Serializable
data class LivePlaylist(
    val id: String,
    val name: String,
    val kind: LivePlaylistKind,
    val url: String,
    val user: String = "",
    val password: String = ""
) {
    /** O que a guia usa no lugar do endereco de um add-on; nao leva o link nem a senha. */
    val sourceKey: String get() = LIVE_LIST_PREFIX + id

    override fun toString() = "LivePlaylist($id, $kind)"
}

const val LIVE_LIST_PREFIX = "kfxlist:"

val LiveSource.isPlaylist: Boolean get() = addonBaseUrl.startsWith(LIVE_LIST_PREFIX)
val LiveCategory.isPlaylist: Boolean get() = addonBaseUrl.startsWith(LIVE_LIST_PREFIX)
val LiveChannel.isPlaylist: Boolean get() = addonBaseUrl.startsWith(LIVE_LIST_PREFIX)

/** Um canal da lista com o que e preciso para tocar. */
class PlaylistChannel(
    val id: String,
    val name: String,
    val logo: String?,
    val group: String?,
    val epgId: String?,
    val urls: List<String>,
    val headers: Map<String, String> = emptyMap()
)

/** O link da lista como digitado, com http quando faltou; null quando nao e um link. */
fun normalizePlaylistUrl(input: String): String? {
    val text = input.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() }) return null
    val full = if (text.contains("://")) text else "http://$text"
    val uri = runCatching { URI(full) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host.isNullOrBlank()) return null
    return full
}

/** "servidor.tv:8080/qualquer/coisa" -> "http://servidor.tv:8080". */
fun normalizeXtreamServer(input: String): String? {
    val uri = URI(normalizePlaylistUrl(input) ?: return null)
    return "${uri.scheme.lowercase()}://${uri.host}" + if (uri.port > 0) ":${uri.port}" else ""
}

private fun String.urlEncoded(): String = URLEncoder.encode(this, "UTF-8").replace("+", "%20")

fun LivePlaylist.xtreamApi(action: String?): String =
    "$url/player_api.php?username=${user.urlEncoded()}&password=${password.urlEncoded()}" + (action?.let { "&action=$it" } ?: "")

fun LivePlaylist.xtreamEpgUrl(): String = "$url/xmltv.php?username=${user.urlEncoded()}&password=${password.urlEncoded()}"

/** O endereco de um canal Xtream e previsivel: servidor, conta e numero do canal. */
fun LivePlaylist.xtreamStreamUrls(streamId: String, formats: List<String> = XTREAM_FORMATS): List<String> =
    formats.map { "$url/live/${user.urlEncoded()}/${password.urlEncoded()}/$streamId.$it" }

private val XTREAM_FORMATS = listOf("m3u8", "ts")

const val XTREAM_ID_PREFIX = "kfxxt:"
private const val M3U_ID_PREFIX = "kfxm3u:"

class M3uResult(val channels: List<PlaylistChannel>, val epgUrl: String?, val total: Int)

/** null quando o texto nao e uma lista de canais (pagina de erro, ou o video de um canal so). */
fun parseM3u(reader: Reader, playlistUrl: String, maxChannels: Int): M3uResult? {
    val lines = reader as? BufferedReader ?: BufferedReader(reader, 64 * 1024)
    val channels = LinkedHashMap<String, PlaylistChannel>()
    val base = runCatching { URI(playlistUrl) }.getOrNull()
    var epgUrl: String? = null
    var started = false
    var total = 0
    var info: String? = null
    var group: String? = null
    var headers = LinkedHashMap<String, String>()
    while (true) {
        val line = (lines.readLine() ?: break).trim().removePrefix("\uFEFF")
        if (line.isEmpty()) continue
        if (!started) {
            if (!line.startsWith("#") && !line.isHttp()) return null
            started = true
        }
        when {
            line.startsWith("#EXTM3U", true) ->
                epgUrl = listOf("url-tvg", "x-tvg-url", "tvg-url").firstNotNullOfOrNull { m3uAttribute(line, it) }
                    ?.split(',')?.map { it.trim() }?.firstOrNull { it.isHttp() }
            line.startsWith("#EXT-X-TARGETDURATION", true) || line.startsWith("#EXT-X-STREAM-INF", true) -> return null
            line.startsWith("#EXTINF:", true) -> {
                if (info != null) headers = LinkedHashMap()
                info = line
                group = null
            }
            line.startsWith("#EXTGRP:", true) -> group = line.substring(8).trim().ifEmpty { null }
            line.startsWith("#EXTVLCOPT:", true) -> {
                val option = line.substring(11)
                val value = option.substringAfter('=', "").trim()
                when (option.substringBefore('=').trim().lowercase()) {
                    "http-user-agent" -> headers.putHeader("User-Agent", value)
                    "http-referrer", "http-referer" -> headers.putHeader("Referer", value)
                    "http-origin" -> headers.putHeader("Origin", value)
                }
            }
            line.startsWith("#") -> Unit
            else -> {
                line.substringAfter('|', "").split('&').filter { '=' in it }.forEach { option ->
                    val name = option.substringBefore('=').trim()
                    val value = runCatching { java.net.URLDecoder.decode(option.substringAfter('='), "UTF-8") }.getOrDefault("")
                    listOf("User-Agent", "Referer", "Origin").firstOrNull { it.equals(name, true) }?.let { headers.putHeader(it, value) }
                }
                val url = resolveM3uUrl(base, line.substringBefore('|').trim())
                if (url != null && !url.isVideoFile()) {
                    total++
                    val tags = info.orEmpty()
                    val epgId = m3uAttribute(tags, "tvg-id")
                    val name = m3uTitle(tags) ?: m3uAttribute(tags, "tvg-name") ?: "Canal $total"
                    val section = m3uAttribute(tags, "group-title") ?: group
                    // O endereco costuma mudar; o canal continua o mesmo para os favoritos.
                    var id = M3U_ID_PREFIX + stableHash(epgId ?: url, name, section.orEmpty())
                    if (channels[id]?.let { it.urls.first() != url } == true) id = M3U_ID_PREFIX + stableHash(id, url)
                    if (channels.size < maxChannels && id !in channels) {
                        channels[id] = PlaylistChannel(
                            id, name, m3uAttribute(tags, "tvg-logo")?.takeIf { it.isHttp() }, section, epgId, listOf(url), headers.toMap()
                        )
                    }
                }
                info = null
                group = null
                headers = LinkedHashMap()
            }
        }
    }
    return if (started) M3uResult(channels.values.toList(), epgUrl, total) else null
}

private fun MutableMap<String, String>.putHeader(name: String, value: String) {
    if (value.isNotEmpty() && value.none { it == '\r' || it == '\n' }) put(name, value)
}

private fun String.isHttp() = startsWith("http://", true) || startsWith("https://", true)

/** Muitas listas trazem tambem filmes e series, que nao sao canais. */
private fun String.isVideoFile(): Boolean {
    val path = substringBefore('?').lowercase()
    return "/movie/" in path || "/series/" in path || VIDEO_FILES.any { path.endsWith(it) }
}

private val VIDEO_FILES = listOf(".mp4", ".mkv", ".avi", ".mov", ".wmv", ".m4v")

private fun resolveM3uUrl(base: URI?, url: String): String? = when {
    url.isHttp() -> url
    "://" in url || base == null -> null
    else -> runCatching { base.resolve(url).toString() }.getOrNull()?.takeIf { it.isHttp() }
}

/** O valor de chave="valor"; palavras dentro das aspas de outro valor nao contam como chave. */
internal fun m3uAttribute(line: String, key: String): String? {
    var index = 0
    while (index < line.length) {
        val start = index
        while (index < line.length && line[index] != '=' && !line[index].isWhitespace() && line[index] != '"') index++
        if (index < line.length && line[index] == '=') {
            val name = line.substring(start, index).substringAfterLast(',')
            index++
            val quote = line.getOrNull(index)?.takeIf { it == '"' || it == '\'' }
            val from = if (quote != null) index + 1 else index
            var end = from
            while (end < line.length && if (quote != null) line[end] != quote else !line[end].isWhitespace() && line[end] != ',') end++
            if (name.equals(key, true)) return line.substring(from, end).trim().ifEmpty { null }
            index = if (quote != null) end + 1 else end
        } else {
            index++
        }
    }
    return null
}

/** O nome vem depois da primeira virgula fora de aspas. */
private fun m3uTitle(line: String): String? {
    var quoted = false
    line.forEachIndexed { index, char ->
        if (char == '"') quoted = !quoted
        if (char == ',' && !quoted) return line.substring(index + 1).trim().ifEmpty { null }
    }
    return null
}

private fun stableHash(vararg parts: String): String {
    var hash = -3750763034362895579L
    parts.forEach { part ->
        part.forEach { hash = (hash xor it.code.toLong()) * 1099511628211L }
        hash = (hash xor 31L) * 1099511628211L
    }
    return java.lang.Long.toHexString(hash)
}

enum class XtreamAccountState { ACTIVE, FULL, EXPIRED, REFUSED }

/** [formats] na ordem em que vale tentar: os que a conta diz oferecer primeiro. */
class XtreamAccount(val state: XtreamAccountState, val formats: List<String>)

/** O que a conta responde; null quando a resposta nao e de um servidor Xtream. */
fun parseXtreamAccount(reader: Reader, nowMs: Long): XtreamAccount? {
    var known = false
    val allowed = HashSet<String>()
    var auth = 1L
    var status = ""
    var expires = 0L
    var active = 0L
    var max = 0L
    JsonReader(reader).apply { isLenient = true }.use { json ->
        if (json.peek() != JsonToken.BEGIN_OBJECT) return null
        json.fields { name ->
            if (name == "user_info" && json.peek() == JsonToken.BEGIN_OBJECT) {
                known = true
                json.fields { field ->
                    if (field == "allowed_output_formats" && json.peek() == JsonToken.BEGIN_ARRAY) {
                        json.beginArray()
                        while (json.hasNext()) json.text()?.let { allowed += it.lowercase() }
                        json.endArray()
                        return@fields
                    }
                    val value = json.text().orEmpty()
                    when (field) {
                        "auth" -> auth = value.toLongOrNull() ?: 0L
                        "status" -> status = value.lowercase()
                        "exp_date" -> expires = value.toLongOrNull() ?: 0L
                        "active_cons" -> active = value.toLongOrNull() ?: 0L
                        "max_connections" -> max = value.toLongOrNull() ?: 0L
                    }
                }
            } else {
                json.skipValue()
            }
        }
    }
    if (!known) return null
    val state = when {
        auth != 1L -> XtreamAccountState.REFUSED
        status == "expired" || (expires > 0 && expires * 1000 < nowMs) -> XtreamAccountState.EXPIRED
        status.isNotEmpty() && status != "active" -> XtreamAccountState.REFUSED
        max in 1..active -> XtreamAccountState.FULL
        else -> XtreamAccountState.ACTIVE
    }
    return XtreamAccount(state, XTREAM_FORMATS.sortedByDescending { it in allowed })
}

fun parseXtreamCategories(reader: Reader): Map<String, String> {
    val categories = LinkedHashMap<String, String>()
    JsonReader(reader).apply { isLenient = true }.use { json ->
        json.objects {
            var id: String? = null
            var title: String? = null
            json.fields { field ->
                when (field) {
                    "category_id" -> id = json.text()
                    "category_name" -> title = json.text()
                    else -> json.skipValue()
                }
            }
            if (id != null && !title.isNullOrBlank()) categories[id!!] = title!!.trim()
        }
    }
    return categories
}

/** null quando a resposta nao e uma lista. Os canais saem na ordem das categorias do servidor. */
fun parseXtreamChannels(
    reader: Reader, categories: Map<String, String>, maxChannels: Int, urls: (String) -> List<String>
): List<PlaylistChannel>? {
    val channels = LinkedHashMap<String, PlaylistChannel>()
    JsonReader(reader).apply { isLenient = true }.use { json ->
        if (json.peek() != JsonToken.BEGIN_ARRAY) return null
        json.objects {
            var id: String? = null
            var name: String? = null
            var logo: String? = null
            var category: String? = null
            var epgId: String? = null
            json.fields { field ->
                when (field) {
                    "stream_id" -> id = json.text()
                    "name" -> name = json.text()
                    "stream_icon" -> logo = json.text()
                    "category_id" -> category = json.text()
                    "epg_channel_id" -> epgId = json.text()
                    else -> json.skipValue()
                }
            }
            val streamId = id?.takeIf { it.isNotBlank() && it.all(Char::isLetterOrDigit) }
            if (streamId != null && !name.isNullOrBlank() && channels.size < maxChannels) {
                val key = XTREAM_ID_PREFIX + streamId
                channels[key] = PlaylistChannel(
                    key, name!!.trim(), logo?.takeIf { it.isHttp() }, category?.let(categories::get),
                    epgId?.takeIf { it.isNotBlank() }, urls(streamId)
                )
            }
        }
    }
    val order = categories.values.withIndex().associate { it.value to it.index }
    return channels.values.sortedBy { order[it.group] ?: Int.MAX_VALUE }
}

private inline fun JsonReader.fields(read: (String) -> Unit) {
    beginObject()
    while (hasNext()) read(nextName())
    endObject()
}

private inline fun JsonReader.objects(read: () -> Unit) {
    if (peek() != JsonToken.BEGIN_ARRAY) return
    beginArray()
    while (hasNext()) if (peek() == JsonToken.BEGIN_OBJECT) read() else skipValue()
    endArray()
}

/** Numero ou texto, porque cada servidor manda de um jeito. */
private fun JsonReader.text(): String? = when (peek()) {
    JsonToken.STRING, JsonToken.NUMBER -> nextString()
    JsonToken.BOOLEAN -> if (nextBoolean()) "1" else "0"
    else -> {
        skipValue()
        null
    }
}

fun PlaylistChannel.toLiveChannel(playlist: LivePlaylist): LiveChannel = LiveChannel(
    id = id, type = "tv", name = name, logo = logo, group = group,
    addonBaseUrl = playlist.sourceKey, addonName = playlist.name, epgId = epgId
)

/** A lista entra na guia como um add-on com uma categoria so; os grupos dela viram as linhas de baixo. */
fun LivePlaylist.toLiveSource(allChannels: String): LiveSource = LiveSource(
    sourceKey, name,
    listOf(
        LiveCategory(
            key = "$sourceKey|tv|all|", title = allChannels, subtitle = null, addonBaseUrl = sourceKey, addonId = sourceKey,
            addonName = name, catalogId = "all", catalogName = name, type = "tv", extraArgs = emptyMap(),
            supportsSkip = false, skipStep = 0, isGenre = false
        )
    )
)

enum class LiveHealthState { CHECKING, ONLINE, PARTIAL, OFFLINE }

/** Como esta um add-on ou uma lista agora. [tested] 0 quando so a lista respondeu, sem testar canais. */
data class LiveHealth(val state: LiveHealthState, val working: Int = 0, val tested: Int = 0)

fun liveHealthOf(working: Int, tested: Int): LiveHealth = LiveHealth(
    when {
        working == 0 -> LiveHealthState.OFFLINE
        working * 2 < tested -> LiveHealthState.PARTIAL
        else -> LiveHealthState.ONLINE
    },
    working, tested
)

/** Alguns canais espalhados pela lista, para a amostra nao cair toda no mesmo grupo. */
fun <T> liveSample(items: List<T>, count: Int): List<T> =
    if (items.size <= count) items else List(count) { items[((it + 0.5) * items.size / count).toInt()] }
