package com.nuvio.tv.data.timingbank

import com.nuvio.tv.data.repository.SkipInterval
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A conversa com o Banco de Minutagens: os enderecos que ele aceita e o que ele devolve. */
internal object TimingBankProtocol {
    const val PROVIDER = "timingbank"

    // O script identifica o envio do player por este nome; e o mesmo que o Legacy manda.
    private const val SOURCE = "Legacy"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** O link digitado, sem espacos; "" apaga; null = nao e um link http(s). */
    fun normalizeUrl(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) return null
        return trimmed.takeWhile { !it.isWhitespace() }
    }

    fun importUrl(base: String): String = base + separator(base) + "action=import_to_app"

    fun sendUrl(base: String, item: SavedTiming): String = buildString {
        append(base).append(separator(base))
        append("action=receber_do_player&origem=").append(SOURCE)
        append("&imdb=").append(encode(item.key.imdbId))
        append("&serie=").append(encode(item.seriesName))
        append("&t=").append(item.key.season).append("&e=").append(item.key.episode)
        if (item.tmdbId > 0) {
            append("&tmdb=").append(item.tmdbId)
            if (item.tmdbEpisode > 0) append("&tt=").append(item.tmdbSeason).append("&te=").append(item.tmdbEpisode)
        }
        TimingSegment.entries.forEach { segment ->
            item.marks[segment].start?.let { append('&').append(segment.startParam).append('=').append(it) }
            item.marks[segment].end?.let { append('&').append(segment.endParam).append('=').append(it) }
        }
        TimingSegment.entries.forEach { if (item.marks[it].absent) append('&').append(it.absentParam).append("=1") }
        if (item.durationSeconds > 0) append("&dur=").append(item.durationSeconds)
    }

    private fun separator(base: String): Char = if ('?' in base) '&' else '?'

    /** RFC 3986: so letras, digitos e -._~ passam (espaco vira %20). */
    fun encode(value: String): String = buildString {
        value.toByteArray(Charsets.UTF_8).forEach { byte ->
            val c = (byte.toInt() and 0xFF).toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-._~") append(c)
            else append('%').append("%02X".format(byte.toInt() and 0xFF))
        }
    }

    fun isSuccess(httpCode: Int, body: String?): Boolean =
        httpCode in 200..299 && body?.let(::parseObject)?.isSuccessful() == true

    /** null = a resposta nao serve (erro, pagina de login, JSON quebrado). */
    fun parseTimings(body: String): BankTimings? {
        val root = parseObject(body)?.takeIf { it.isSuccessful() } ?: return null
        val fixed = root.objects("fixedTimings").mapNotNull { item ->
            val tmdb = item.text("tmdbId") ?: return@mapNotNull null
            val seconds = TimingSegment.entries.mapNotNull { segment ->
                item.text(segment.bankField)?.let(::parseTime)?.takeIf { it > 0 }?.let { segment to it }
            }.toMap()
            if (seconds.isEmpty()) null else tmdb to seconds
        }.toMap()
        val imdbByTmdb = root.objects("series").mapNotNull { item ->
            val tmdb = item.text("tmdbId") ?: return@mapNotNull null
            item.text("imdbId")?.let { tmdb to it }
        }.toMap()
        val episodes = root.objects("episodes").mapNotNull { item ->
            val tmdb = item.text("tmdbId") ?: return@mapNotNull null
            val season = item.number("season") ?: return@mapNotNull null
            val number = item.number("number") ?: return@mapNotNull null
            val intervals = TimingSegment.entries.mapNotNull { item.interval(it) }
            if (intervals.isEmpty()) null else BankEpisodeKey(tmdb, season, number) to intervals
        }.toMap()
        return BankTimings(fixed, imdbByTmdb, episodes)
    }

    /**
     * "MM:SS" (minutos sem limite) ou "HH:MM:SS". A planilha as vezes devolve "01:30:00" para 1 min 30:
     * com os segundos zerados, vale como MM:SS.
     */
    fun parseTime(text: String): Int? {
        val parts = text.trimStart(' ', '\'').trimEnd(' ').split(':')
        if (parts.size !in 2..3) return null
        val n = parts.map { part ->
            part.takeIf { it.isNotEmpty() && it.length <= 6 && it.all { c -> c in '0'..'9' } }?.toInt() ?: return null
        }
        if (n[1] >= 60) return null
        if (n.size == 2 || n[2] == 0) return n[0] * 60 + n[1]
        return if (n[2] < 60) n[0] * 3600 + n[1] * 60 + n[2] else null
    }

    private fun parseObject(body: String): JsonObject? =
        runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    private fun JsonObject.isSuccessful(): Boolean = text("success") == "true"

    private fun JsonObject.objects(name: String): List<JsonObject> =
        (this[name] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

    private fun JsonElement?.asText(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.text(name: String): String? = this[name].asText()

    private fun JsonObject.number(name: String): Int? = text(name)?.filter { it in '0'..'9' }?.toIntOrNull()

    private fun JsonObject.interval(segment: TimingSegment): SkipInterval? {
        val range = this[segment.bankField] as? JsonObject ?: return null
        val start = range.text("start")?.let(::parseTime) ?: return null
        val end = range.text("end")?.let(::parseTime) ?: return null
        if (end <= start) return null
        return SkipInterval(start.toDouble(), end.toDouble(), segment.skipType, PROVIDER)
    }
}

internal data class BankEpisodeKey(val tmdbId: String, val season: Int, val episode: Int)

/** A planilha inteira, como o celular tambem importa. */
internal class BankTimings(
    private val fixed: Map<String, Map<TimingSegment, Int>> = emptyMap(),
    private val imdbByTmdb: Map<String, String> = emptyMap(),
    private val episodes: Map<BankEpisodeKey, List<SkipInterval>> = emptyMap()
) {
    val fixedSeriesCount: Int get() = fixed.size
    val episodeCount: Int get() = episodes.size

    private fun bankIds(episode: TimingEpisode): List<String> = buildList {
        episode.tmdbId?.let { add(it.toString()) }
        imdbByTmdb.forEach { (tmdb, imdb) -> if (imdb == episode.key.imdbId && tmdb !in this) add(tmdb) }
    }

    fun fixedSeconds(episode: TimingEpisode, segment: TimingSegment): Int? =
        bankIds(episode).firstNotNullOfOrNull { fixed[it] }?.get(segment)

    /** O banco numera pelo TMDB: esse par vale mais que o do catalogo. */
    fun intervals(episode: TimingEpisode): List<SkipInterval> {
        val season = episode.tmdbSeason ?: episode.key.season
        val number = episode.tmdbEpisode ?: episode.key.episode
        return bankIds(episode).firstNotNullOfOrNull { episodes[BankEpisodeKey(it, season, number)] }.orEmpty()
    }
}
