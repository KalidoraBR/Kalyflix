package com.nuvio.tv.domain.model

import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

// KALYFLIX: a programacao dos canais. Os add-ons nao dizem o que esta passando; a grade vem de um
// arquivo publico e e casada com o canal pelo nome. Na duvida o canal fica sem programacao: mostrar o
// programa errado e pior do que nao mostrar nenhum.

data class EpgProgram(val startMs: Long, val endMs: Long, val title: String)

/** Os programas de um canal em ordem, sem sobreposicao. */
class EpgSchedule private constructor(
    private val starts: LongArray,
    private val ends: LongArray,
    private val titles: Array<String>
) {
    val size: Int get() = starts.size

    operator fun get(index: Int) = EpgProgram(starts[index], ends[index], titles[index])

    /** O primeiro programa que ainda nao tinha acabado em [timeMs]; [size] quando a grade acabou. */
    private fun firstEndingAfter(timeMs: Long): Int {
        var low = 0
        var high = size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (ends[middle] <= timeMs) low = middle + 1 else high = middle
        }
        return low
    }

    fun at(timeMs: Long): EpgProgram? = firstEndingAfter(timeMs).let { if (it < size && starts[it] <= timeMs) get(it) else null }

    fun nextAfter(timeMs: Long): EpgProgram? {
        var index = firstEndingAfter(timeMs)
        if (index < size && starts[index] <= timeMs) index++
        return if (index < size) get(index) else null
    }

    fun between(fromMs: Long, toMs: Long): List<EpgProgram> {
        val first = firstEndingAfter(fromMs)
        var last = first
        while (last < size && starts[last] < toMs) last++
        return (first until last).map(::get)
    }

    companion object {
        fun of(programs: List<EpgProgram>): EpgSchedule {
            val kept = ArrayList<EpgProgram>(programs.size)
            programs.sortedBy { it.startMs }.forEach { program ->
                val last = kept.lastOrNull()
                when {
                    program.endMs <= program.startMs || program.startMs == last?.startMs -> Unit
                    last != null && last.endMs > program.startMs -> {
                        kept[kept.lastIndex] = last.copy(endMs = program.startMs)
                        kept += program
                    }
                    else -> kept += program
                }
            }
            return EpgSchedule(
                LongArray(kept.size) { kept[it].startMs }, LongArray(kept.size) { kept[it].endMs }, Array(kept.size) { kept[it].title }
            )
        }
    }
}

class EpgChannel(val id: String, val names: List<String>, val schedule: EpgSchedule)

class LiveEpg private constructor(
    channels: List<EpgChannel>,
    private val base: LiveEpg?,
    /** A programacao que veio com cada lista da pessoa: lista -> codigo do canal -> grade. */
    private val own: Map<String, Map<String, EpgSchedule>>
) {
    constructor(channels: List<EpgChannel>) : this(channels, null, emptyMap())

    /** A mesma programacao publica com a das listas por cima. */
    fun withOwn(own: Map<String, Map<String, EpgSchedule>>): LiveEpg = LiveEpg(emptyList(), base ?: this, own)

    fun schedule(channel: LiveChannel): EpgSchedule? =
        channel.epgId?.let { own[channel.addonBaseUrl]?.get(it.trim().lowercase()) } ?: schedule(channel.name)

    private val byKey = HashMap<String, EpgSchedule>()
    /** Comeco do nome, em palavras inteiras -> a grade, ou null quando ha mais de um canal assim. */
    private val byPrefix = HashMap<String, EpgSchedule?>()
    private val matches = ConcurrentHashMap<String, EpgSchedule>()

    val channelCount: Int = channels.size

    init {
        // O mesmo canal vem em mais de um arquivo: fica a grade mais completa.
        channels.filter { it.schedule.size > 0 }.sortedByDescending { it.schedule.size }.forEach { channel ->
            val words = (channel.names + epgIdToName(channel.id)).flatMapTo(LinkedHashSet()) { listOf(epgWords(it, false), epgWords(it, true)) }
            words.filter { it.isNotEmpty() }.forEach { byKey.putIfAbsent(it.joinToString(""), channel.schedule) }
        }
        channels.filter { it.schedule.size > 0 }.forEach { channel ->
            val schedule = byKey[epgWords(channel.names.firstOrNull() ?: epgIdToName(channel.id), false).joinToString("")] ?: channel.schedule
            val prefixes = (channel.names + epgIdToName(channel.id)).flatMapTo(HashSet()) { name ->
                val words = epgWords(name, false)
                (1 until words.size).filterNot { words[it].isNumber() }.map { words.take(it).joinToString("") }
            }
            prefixes.filter { it.length >= MIN_PREFIX }.forEach { prefix ->
                if (prefix !in byPrefix) byPrefix[prefix] = schedule else if (byPrefix[prefix] !== schedule) byPrefix[prefix] = null
            }
        }
    }

    fun schedule(channelName: String): EpgSchedule? = base?.schedule(channelName) ?: if (base != null) null else
        matches.getOrPut(channelName) { find(channelName) ?: NONE }.takeIf { it !== NONE }

    private fun find(name: String): EpgSchedule? {
        val words = epgWords(name, false)
        val short = epgWords(name, true)
        if (words.isEmpty()) return null
        val key = words.joinToString("")
        byKey[key]?.let { return it }
        if (short.isNotEmpty()) byKey[short.joinToString("")]?.let { return it }
        (ALIASES[key] ?: ALIASES[short.joinToString("")])?.let { alias -> byKey[alias]?.let { return it } }
        // Canais "24h" de um filme ou serie so nao estao em grade nenhuma.
        if (NONSTOP.containsMatchIn(name)) return null
        // "Record TV Paulista" -> "Record TV", nunca "Pro TV 2" -> "Pro TV".
        for (count in words.size - 1 downTo maxOf(1, words.size - MAX_EXTRA_WORDS)) {
            if (words[count].isNumber()) continue
            val prefix = words.take(count).joinToString("")
            if (prefix.length >= MIN_PREFIX) byKey[prefix]?.let { return it }
        }
        if (key.length >= MIN_PREFIX) byPrefix[key]?.let { return it }
        // Afiliada: "SBT RJ", "TV Cidade - Record TV".
        for (from in words.indices) {
            for (to in minOf(words.size, from + 2) downTo from + 1) {
                val network = words.subList(from, to).joinToString("")
                if (network !in NETWORKS || words.getOrNull(to)?.isNumber() == true) continue
                byKey[network]?.let { return it }
                byKey.entries.filter { it.key.startsWith(network) && !it.key.drop(network.length).first().isDigit() }
                    .minByOrNull { if (it.key == network + "sp" || it.key == network + "saopaulo") 0 else it.key.length }
                    ?.let { if (words.size == to - from) return it.value }
            }
        }
        return null
    }

    private companion object {
        const val MIN_PREFIX = 4
        const val MAX_EXTRA_WORDS = 2
        val NONE = EpgSchedule.of(emptyList())
        val NONSTOP = Regex("\\b24\\s*(h|hs|hrs|horas|/\\s*7)\\b", RegexOption.IGNORE_CASE)
        val NETWORKS = setOf("globo", "tvglobo", "sbt", "record", "recordtv", "band", "redetv", "cultura", "tvcultura", "tvbrasil", "gazeta", "tvgazeta")
        val ALIASES = mapOf(
            "h2" to "history2", "premiere1" to "premiereclubes", "discoveryhh" to "discoveryhomehealth",
            "universaltv" to "universal", "sonychannel" to "sony", "cnbbrasil" to "cnbc", "historychannel" to "history"
        )
    }
}

private fun String.isNumber() = isNotEmpty() && all { it.isDigit() }

private val COUNTRY_PREFIX = Regex("^\\s*(?:[|\\[(]\\s*\\p{L}{2,4}\\s*[|\\])]|\\p{L}{2,4}\\s*[:|])\\s*")
private val MARKS = Regex("\\p{M}+")
private val SEPARATORS = Regex("[^\\p{L}\\p{Nd}]+")
private val QUALITY_WORDS = setOf(
    "hd", "fhd", "uhd", "4k", "8k", "sd", "hdtv", "fullhd", "hevc", "h265", "h264", "raw", "50fps", "60fps", "25fps",
    "1080p", "1080i", "720p", "2160p", "backup", "hq", "lq", "alt"
)
private val GENERIC_WORDS = setOf("canal", "channel", "tv", "rede", "and", "e")

/** O nome em palavras sem acento, pais nem qualidade; [short] tira tambem "canal", "tv" e "rede". */
internal fun epgWords(name: String, short: Boolean): List<String> {
    val clean = COUNTRY_PREFIX.replace(name, "").ifBlank { name }
    return MARKS.replace(Normalizer.normalize(clean, Normalizer.Form.NFKD), "").lowercase()
        .split(SEPARATORS)
        .filter { it.isNotEmpty() && it !in QUALITY_WORDS && !(short && it in GENERIC_WORDS) }
}

/** "Sao.Paulo/SP..Cartoonito.br" -> "Cartoonito". */
internal fun epgIdToName(id: String): String =
    id.replace(Regex("\\.[a-zA-Z]{2}$"), "").substringAfterLast("..").substringAfterLast('/')
        .replace(Regex("\\([^)]*\\)"), " ").replace('.', ' ').replace('_', ' ').trim()

/** "20251225140000 -0300" em milissegundos; null se nao e uma data. */
fun parseXmltvTime(value: String): Long? {
    if (value.length < 12) return null
    fun digits(from: Int, to: Int): Int {
        var number = 0
        for (index in from until to) {
            val digit = value[index] - '0'
            if (digit !in 0..9) return -1
            number = number * 10 + digit
        }
        return number
    }
    val year = digits(0, 4)
    val month = digits(4, 6)
    val day = digits(6, 8)
    val hour = digits(8, 10)
    val minute = digits(10, 12)
    if (year < 1970 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return null
    // Dias desde 1970 pelo calendario civil, sem criar um Calendar por programa.
    val y = if (month <= 2) year - 1 else year
    val era = y / 400
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    val days = era * 146_097L + dayOfEra - 719_468L
    var minutes = days * 1440 + hour * 60 + minute
    val sign = value.indexOfAny(charArrayOf('+', '-'), 12)
    if (sign > 0 && value.length >= sign + 5) {
        val offset = digits(sign + 1, sign + 3) * 60 + digits(sign + 3, sign + 5)
        if (value[sign] == '+') minutes -= offset else minutes += offset
    }
    return minutes * 60_000L
}
