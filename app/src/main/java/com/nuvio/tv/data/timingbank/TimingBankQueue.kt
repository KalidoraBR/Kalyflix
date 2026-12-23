package com.nuvio.tv.data.timingbank

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

enum class TimingState { EMPTY, NEW, QUEUED, SENT }

enum class SendRequest { QUEUED, NO_LINK, NOTHING_MARKED, INVERTED, UNKNOWN_EPISODE }

/** O que um envio deu: do pedido que a pessoa acabou de fazer, ou de um antigo da fila. */
enum class SendOutcome { SENT, FAILED, QUEUED_ONE_SENT }

/** Um episodio marcado, guardado no aparelho ate (e depois de) chegar ao banco. */
@Serializable
data class SavedTiming(
    val key: EpisodeKey,
    val seriesName: String = "",
    val tmdbId: Int = 0,
    val tmdbSeason: Int = 0,
    val tmdbEpisode: Int = 0,
    val marks: TimingMarks = TimingMarks(),
    val state: TimingState = TimingState.NEW,
    val durationSeconds: Int = 0,
    @Transient val attempts: Int = 0,
    /** Relogio da proxima tentativa; null = pode sair ja. */
    @Transient val nextAttemptAt: Long? = null
)

@Serializable
data class SentTiming(val key: EpisodeKey, val marks: TimingMarks)

internal interface TimingBankStorage {
    fun saveMarks(items: List<SavedTiming>)
    fun saveSent(items: List<SentTiming>)
}

/**
 * As marcas do episodio que esta tocando, as guardadas dos outros e a fila de envio. So regras: quem
 * chama fornece o relogio, faz a rede e usa sempre a mesma thread.
 */
internal class TimingBankQueue(
    private val storage: TimingBankStorage,
    saved: List<SavedTiming>,
    sent: List<SentTiming>,
    startedAt: Long
) {
    // O que ficou na fila da outra sessao espera a abertura do app terminar.
    private var saved = saved.map {
        if (it.state == TimingState.QUEUED) it.copy(nextAttemptAt = startedAt + STARTUP_DELAY_MS) else it
    }
    private var sent = sent
    private var savedState = TimingState.NEW
    private var previous: Pair<EpisodeKey, TimingMarks>? = null
    private var dirtySince: Long? = null
    private var inFlight: SavedTiming? = null
    private var requested: EpisodeKey? = null

    var bank: BankTimings = BankTimings()
        private set
    var episode: TimingEpisode? = null
        private set
    var marks = TimingMarks()
        private set

    val state: TimingState get() = if (marks.isEmpty) TimingState.EMPTY else savedState
    val queuedCount: Int get() = saved.count { it.state == TimingState.QUEUED }
    val isSendingCurrent: Boolean get() = inFlight?.key != null && inFlight?.key == episode?.key
    val savedItems: List<SavedTiming> get() = saved

    fun open(next: TimingEpisode, now: Long) {
        val current = episode
        if (current?.key != next.key) {
            if (current != null && !marks.isEmpty) previous = current.key to marks
            if (dirtySince != null) saveCurrent()
            episode = next
            val restored = saved.firstOrNull { it.key == next.key }
            marks = restored?.marks ?: TimingMarks()
            savedState = restored?.state ?: TimingState.NEW
            dirtySince = null
        } else {
            // So completa: o que ja se sabia nunca se apaga.
            episode = current.copy(
                seriesName = next.seriesName?.takeIf { it.isNotBlank() } ?: current.seriesName,
                tmdbId = next.tmdbId ?: current.tmdbId,
                tmdbSeason = next.tmdbSeason ?: current.tmdbSeason,
                tmdbEpisode = next.tmdbEpisode ?: current.tmdbEpisode
            )
        }
        completeFromFixed(now)
    }

    fun updateBank(timings: BankTimings, now: Long) {
        bank = timings
        completeFromFixed(now)
    }

    private fun completeFromFixed(now: Long) {
        if (marks.isEmpty || savedState != TimingState.NEW) return
        val completed = marks.mapSegments { segment, mark ->
            val fixed = fixedSeconds(segment)
            TimingEdge.entries.fold(mark) { m, edge -> m.complete(edge, fixed) }
        }
        if (completed != marks) change(completed, now)
    }

    fun fixedSeconds(segment: TimingSegment): Int? = episode?.let { bank.fixedSeconds(it, segment) }

    private fun change(value: TimingMarks, now: Long) {
        marks = value
        savedState = TimingState.NEW
        dirtySince = now
    }

    private fun changeSegment(segment: TimingSegment, now: Long, transform: (SegmentMark) -> SegmentMark) {
        if (episode == null) return
        val updated = transform(marks[segment])
        if (updated != marks[segment]) change(marks.with(segment, updated), now)
    }

    fun mark(segment: TimingSegment, edge: TimingEdge, seconds: Double, now: Long) {
        if (episode == null || !seconds.isFinite()) return
        change(marks.with(segment, marks[segment].mark(edge, seconds, fixedSeconds(segment))), now)
    }

    fun adjust(segment: TimingSegment, edge: TimingEdge, delta: Int, now: Long) =
        changeSegment(segment, now) { it.adjust(edge, delta, fixedSeconds(segment)) }

    fun erase(segment: TimingSegment, edge: TimingEdge, now: Long) = changeSegment(segment, now) { it.erase(edge) }

    fun setAbsent(segment: TimingSegment, absent: Boolean, now: Long) =
        changeSegment(segment, now) { if (it.absent == absent) it else it.withAbsent(absent) }

    fun clear(now: Long) {
        if (episode != null) change(TimingMarks(), now)
    }

    /** O outro episodio da mesma serie que se marcou por ultimo. */
    val copySource: EpisodeKey?
        get() = previous?.first?.takeIf { it.imdbId == episode?.key?.imdbId && it != episode?.key }

    fun copyPrevious(now: Long) {
        if (copySource == null) return
        change(previous!!.second.mapSegments { _, mark -> mark.manual() }, now)
    }

    fun requestSend(durationSeconds: Double, now: Long): SendRequest {
        if (marks.isEmpty) return SendRequest.NOTHING_MARKED
        if (marks.hasInverted) return SendRequest.INVERTED
        val key = episode?.key?.takeIf(::isIdentified) ?: return SendRequest.UNKNOWN_EPISODE
        // A tela passa a mostrar o mesmo que o banco vai receber.
        marks = marks.mergedWithSent(sent.firstOrNull { it.key == key }?.marks)
        savedState = TimingState.QUEUED
        saveCurrent(durationSeconds.takeIf { it.isFinite() && it > 0 }?.toInt(), resetAttempts = true)
        requested = key
        return SendRequest.QUEUED
    }

    private fun isIdentified(key: EpisodeKey): Boolean =
        key.imdbId.isNotBlank() && key.imdbId.none { it.isWhitespace() } && key.episode > 0

    private fun saveCurrent(durationSeconds: Int? = null, resetAttempts: Boolean = false) {
        dirtySince = null
        val current = episode?.takeIf { isIdentified(it.key) } ?: return
        val old = saved.firstOrNull { it.key == current.key }
        if (marks.isEmpty && old == null) return
        val others = saved.filter { it.key != current.key }.toMutableList()
        if (!marks.isEmpty) {
            if (others.size >= MAX_SAVED) {
                // Cheia: sai a mais antiga que ja chegou ao banco; sem nenhuma, a ultima.
                val drop = others.indexOfLast { it.state == TimingState.SENT }
                others.removeAt(if (drop >= 0) drop else others.lastIndex)
            }
            val base = old ?: SavedTiming(current.key)
            others.add(
                0,
                base.copy(
                    seriesName = current.seriesName ?: base.seriesName,
                    tmdbId = current.tmdbId ?: base.tmdbId,
                    tmdbSeason = current.tmdbSeason ?: base.tmdbSeason,
                    tmdbEpisode = current.tmdbEpisode ?: base.tmdbEpisode,
                    marks = marks,
                    state = savedState,
                    durationSeconds = durationSeconds ?: base.durationSeconds,
                    attempts = if (resetAttempts) 0 else base.attempts,
                    nextAttemptAt = if (resetAttempts) null else base.nextAttemptAt
                )
            )
        }
        updateSaved(others)
    }

    private fun updateSaved(items: List<SavedTiming>) {
        saved = items
        storage.saveMarks(items)
    }

    /** Grava o que mudou ha mais de [SAVE_DEBOUNCE_MS] (ou tudo, com [force]). */
    fun flush(now: Long, force: Boolean = false) {
        val since = dirtySince ?: return
        if (force || now - since >= SAVE_DEBOUNCE_MS) saveCurrent()
    }

    /** "Tentar agora": esquece as esperas da fila. */
    fun retryNow() {
        saved = saved.map { it.copy(attempts = 0, nextAttemptAt = null) }
    }

    /** O proximo envio que ja pode sair; um de cada vez. */
    fun beginNext(now: Long): SavedTiming? {
        if (inFlight != null) return null
        val next = saved.firstOrNull {
            it.state == TimingState.QUEUED && (it.nextAttemptAt ?: 0L) <= now &&
                // A tela mudou este e ainda nao gravou: quem decide e a gravacao.
                !(dirtySince != null && it.key == episode?.key)
        } ?: return null
        inFlight = next
        return next
    }

    fun finish(success: Boolean, now: Long): SendOutcome? {
        val flying = inFlight ?: return null
        inFlight = null
        val wasRequested = requested == flying.key
        if (wasRequested) requested = null
        if (success) {
            sent = (listOf(SentTiming(flying.key, flying.marks)) + sent.filter { it.key != flying.key }).take(MAX_SENT)
            storage.saveSent(sent)
            val row = saved.firstOrNull { it.key == flying.key }
            // Mexeu nas marcas durante o envio: continuam "nao enviadas".
            val changed = (flying.key == episode?.key && savedState != TimingState.QUEUED) || row?.marks != flying.marks
            if (row?.state == TimingState.QUEUED && !changed) {
                updateSaved(saved.map { if (it.key == flying.key) it.copy(state = TimingState.SENT) else it })
                if (flying.key == episode?.key) savedState = TimingState.SENT
            }
            return if (wasRequested) SendOutcome.SENT else SendOutcome.QUEUED_ONE_SENT
        }
        saved = saved.map {
            if (it.key != flying.key) it
            else it.copy(
                attempts = it.attempts + 1,
                nextAttemptAt = now + RETRY_DELAYS_MS[it.attempts.coerceAtMost(RETRY_DELAYS_MS.lastIndex)]
            )
        }
        return if (wasRequested) SendOutcome.FAILED else null
    }

    /** Quando [flush] ou, com [canSend], [beginNext] voltam a ter o que fazer; null = so quando algo mudar. */
    fun nextWakeAt(canSend: Boolean): Long? {
        val save = dirtySince?.plus(SAVE_DEBOUNCE_MS)
        val send = if (!canSend || inFlight != null) {
            null
        } else {
            saved.filter { it.state == TimingState.QUEUED }.minOfOrNull { it.nextAttemptAt ?: 0L }
        }
        return listOfNotNull(save, send).minOrNull()
    }

    companion object {
        const val MAX_SAVED = 200
        const val MAX_SENT = 400
        const val SAVE_DEBOUNCE_MS = 600L
        const val STARTUP_DELAY_MS = 20_000L
        val RETRY_DELAYS_MS = longArrayOf(60_000L, 120_000L, 300_000L, 600_000L)
    }
}
