package com.nuvio.tv.data.timingbank

import kotlinx.serialization.Serializable
import kotlin.math.floor

/** Os tres trechos do Banco de Minutagens, na ordem em que o banco os espera. */
enum class TimingSegment(
    internal val startParam: String,
    internal val endParam: String,
    internal val absentParam: String,
    /** Nome do trecho na resposta de `import_to_app`. */
    internal val bankField: String,
    internal val skipType: String
) {
    OPENING("ai", "af", "an", "opening", "op"),
    RECAP("ri", "rf", "rn", "recap", "recap"),
    ENDING("ei", "ef", "en", "ending", "ed")
}

enum class TimingEdge {
    START, END;

    val other: TimingEdge get() = if (this == START) END else START
}

/**
 * Um trecho marcado. Tempos em segundos inteiros, como o banco guarda.
 * `*Computed` = o lado saiu da duracao fixa da serie, nao da mao de quem marcou.
 */
@Serializable
data class SegmentMark(
    val start: Int? = null,
    val end: Int? = null,
    val startComputed: Boolean = false,
    val endComputed: Boolean = false,
    /** "Nao possui". */
    val absent: Boolean = false
) {
    val isTouched: Boolean get() = start != null || end != null || absent
    val isInverted: Boolean get() = start != null && end != null && end < start
    internal val count: Int get() = listOfNotNull(start, end).size + if (absent) 1 else 0

    fun time(edge: TimingEdge): Int? = if (edge == TimingEdge.START) start else end
    fun isComputed(edge: TimingEdge): Boolean =
        time(edge) != null && if (edge == TimingEdge.START) startComputed else endComputed

    private fun with(edge: TimingEdge, value: Int?, computed: Boolean): SegmentMark =
        if (edge == TimingEdge.START) copy(start = value, startComputed = computed)
        else copy(end = value, endComputed = computed)

    fun mark(edge: TimingEdge, seconds: Double, fixedSeconds: Int?): SegmentMark {
        if (!seconds.isFinite()) return this
        val whole = floor(seconds.coerceAtLeast(0.0) + 0.5).toInt()
        return with(edge, whole, computed = false).copy(absent = false).complete(edge, fixedSeconds)
    }

    fun adjust(edge: TimingEdge, deltaSeconds: Int, fixedSeconds: Int?): SegmentMark {
        val current = time(edge) ?: return this
        val value = (current + deltaSeconds).coerceAtLeast(0)
        if (value == current) return this
        return with(edge, value, computed = false).complete(edge, fixedSeconds)
    }

    /** O outro lado que so existia por causa deste vai junto. */
    fun erase(edge: TimingEdge): SegmentMark {
        if (time(edge) == null) return this
        val erased = with(edge, null, computed = false)
        return if (erased.isComputed(edge.other)) erased.with(edge.other, null, computed = false) else erased
    }

    fun withAbsent(value: Boolean): SegmentMark = if (value) SegmentMark(absent = true) else copy(absent = false)

    /** Com a duracao fixa da serie, preenche o outro lado, se estiver vazio ou ja calculado. */
    fun complete(edge: TimingEdge, fixedSeconds: Int?): SegmentMark {
        val value = time(edge) ?: return this
        if (fixedSeconds == null || fixedSeconds <= 0 || isComputed(edge)) return this
        if (time(edge.other) != null && !isComputed(edge.other)) return this
        val computed = if (edge == TimingEdge.START) value + fixedSeconds else value - fixedSeconds
        return if (computed < 0) this else with(edge.other, computed, computed = true)
    }

    internal fun manual(): SegmentMark = copy(startComputed = false, endComputed = false)
}

@Serializable
data class TimingMarks(
    val opening: SegmentMark = SegmentMark(),
    val recap: SegmentMark = SegmentMark(),
    val ending: SegmentMark = SegmentMark()
) {
    operator fun get(segment: TimingSegment): SegmentMark = when (segment) {
        TimingSegment.OPENING -> opening
        TimingSegment.RECAP -> recap
        TimingSegment.ENDING -> ending
    }

    fun with(segment: TimingSegment, mark: SegmentMark): TimingMarks = when (segment) {
        TimingSegment.OPENING -> copy(opening = mark)
        TimingSegment.RECAP -> copy(recap = mark)
        TimingSegment.ENDING -> copy(ending = mark)
    }

    inline fun mapSegments(transform: (TimingSegment, SegmentMark) -> SegmentMark): TimingMarks =
        TimingSegment.entries.fold(this) { marks, segment -> marks.with(segment, transform(segment, marks[segment])) }

    val count: Int get() = TimingSegment.entries.sumOf { this[it].count }
    val isEmpty: Boolean get() = count == 0
    val hasInverted: Boolean get() = TimingSegment.entries.any { this[it].isInverted }

    /** O banco grava cada envio como o episodio inteiro: leva junto o que ja tinha ido e nao foi tocado agora. */
    internal fun mergedWithSent(sent: TimingMarks?): TimingMarks =
        if (sent == null) this else mapSegments { segment, mark -> if (mark.isTouched) mark else sent[segment].manual() }
}

@Serializable
data class EpisodeKey(val imdbId: String, val season: Int, val episode: Int)

/** O que o player sabe do episodio. O TMDB e o nome podem chegar depois do resto. */
data class TimingEpisode(
    val key: EpisodeKey,
    val seriesName: String? = null,
    val tmdbId: Int? = null,
    /** Temporada e episodio na numeracao do TMDB, quando se sabe. */
    val tmdbSeason: Int? = null,
    val tmdbEpisode: Int? = null
)
