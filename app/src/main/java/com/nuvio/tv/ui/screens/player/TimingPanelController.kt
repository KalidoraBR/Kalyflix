package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.segmentCategory
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.data.timingbank.TimingEdge
import com.nuvio.tv.data.timingbank.TimingSegment

internal enum class TimingPanelAction { SEND, COPY_PREVIOUS, FROM_APP, CLEAR }

internal interface TimingPanelHost {
    val bank: TimingBankUiState
    val positionSeconds: Double
    /** Os trechos que o app ja sabe deste episodio. */
    val appIntervals: List<SkipInterval>
    fun mark(segment: TimingSegment, edge: TimingEdge, seconds: Double)
    fun adjust(segment: TimingSegment, edge: TimingEdge, delta: Int)
    fun setAbsent(segment: TimingSegment, absent: Boolean)
    fun clear()
    fun copyPrevious()
    fun send()
    /** Leva o video a [seconds] depois de [delayMs]; pedidos seguidos viram uma busca so. */
    fun seek(seconds: Int, delayMs: Long)
    fun onImportedFromApp()
    fun close()
}

/**
 * As teclas do painel "Marcar minutagem", iguais as do Legacy: uma grade de tres trechos por INICIO, FIM e
 * NAO POSSUI, e a fileira de botoes embaixo. OK num tempo marca onde o video esta e entra no ajuste fino.
 */
internal class TimingPanelController(private val host: TimingPanelHost) {
    var row by mutableIntStateOf(0)
        private set
    var column by mutableIntStateOf(0)
        private set
    var adjusting by mutableStateOf(false)
        private set

    val actions: List<TimingPanelAction>
        get() = buildList {
            add(TimingPanelAction.SEND)
            if (host.bank.canCopyPrevious) add(TimingPanelAction.COPY_PREVIOUS)
            if (knownIntervals().isNotEmpty()) add(TimingPanelAction.FROM_APP)
            add(TimingPanelAction.CLEAR)
        }

    /** Abre no primeiro tempo que falta. */
    fun reset() {
        adjusting = false
        row = 0
        column = 0
        TimingSegment.entries.forEach { segment ->
            val mark = host.bank.marks[segment]
            if (mark.absent) return@forEach
            TimingEdge.entries.forEach { edge ->
                if (mark.time(edge) == null) {
                    row = segment.ordinal
                    column = edge.ordinal
                    return
                }
            }
        }
    }

    /** true = o Voltar so saiu do ajuste. */
    fun onBack(): Boolean = adjusting.also { adjusting = false }

    fun onKey(keyCode: Int, repeatCount: Int = 0) {
        if (row == ACTIONS_ROW) column = column.coerceAtMost(actions.lastIndex)
        val confirm = isTimingConfirmKey(keyCode)
        if (confirm && repeatCount > 0) return
        if (adjusting) {
            val segment = TimingSegment.entries[row]
            val edge = TimingEdge.entries[column]
            when {
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    host.adjust(segment, edge, if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
                    host.bank.marks[segment].time(edge)?.let { host.seek(it, ADJUST_SEEK_DELAY_MS) }
                    return
                }
                confirm -> {
                    adjusting = false
                    return
                }
                keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> adjusting = false
                else -> return
            }
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) {
                row--
                column = column.coerceAtMost(ABSENT_COLUMN)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < ACTIONS_ROW) {
                row++
                if (row == ACTIONS_ROW) column = 0
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (column > 0) column--
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val last = if (row == ACTIONS_ROW) actions.lastIndex else ABSENT_COLUMN
                if (column < last) column++
            }
            else -> if (confirm) confirm()
        }
    }

    private fun confirm() {
        if (row == ACTIONS_ROW) {
            when (actions[column]) {
                TimingPanelAction.SEND -> host.send()
                TimingPanelAction.COPY_PREVIOUS -> host.copyPrevious()
                TimingPanelAction.FROM_APP -> importFromApp()
                TimingPanelAction.CLEAR -> {
                    host.clear()
                    row = 0
                    column = 0
                }
            }
            return
        }
        val segment = TimingSegment.entries[row]
        if (column == ABSENT_COLUMN) host.setAbsent(segment, !host.bank.marks[segment].absent) else markHere(segment)
    }

    private fun markHere(segment: TimingSegment) {
        val edge = TimingEdge.entries[column]
        host.mark(segment, edge, host.positionSeconds)
        adjusting = true
        val mark = host.bank.marks[segment]
        if (!mark.isComputed(edge.other)) return
        // A duracao fixa deu o outro lado. Marcou o inicio: o foco e o video vao ao fim, para conferir.
        if (edge == TimingEdge.START) column = TimingEdge.END.ordinal
        mark.end?.let { host.seek(it, COMPUTED_SEEK_DELAY_MS) }
    }

    private fun knownIntervals(): Map<TimingSegment, SkipInterval> = TimingSegment.entries.mapNotNull { segment ->
        host.appIntervals.firstOrNull {
            segmentCategory(it.type) == segment.category && it.endTime > it.startTime && it.endTime < MAX_TIME_SEC
        }?.let { segment to it }
    }.toMap()

    private fun importFromApp() {
        knownIntervals().forEach { (segment, interval) ->
            host.mark(segment, TimingEdge.START, interval.startTime)
            host.mark(segment, TimingEdge.END, interval.endTime)
        }
        host.onImportedFromApp()
    }

    companion object {
        const val ABSENT_COLUMN = 2
        val ACTIONS_ROW = TimingSegment.entries.size
        const val ADJUST_SEEK_DELAY_MS = 350L
        const val COMPUTED_SEEK_DELAY_MS = 60L

        // Um fim "sem fim" (Double.MAX_VALUE) nao e um tempo que se possa trazer.
        private const val MAX_TIME_SEC = 100_000.0
    }
}

private val TimingSegment.category: String
    get() = when (this) {
        TimingSegment.OPENING -> "opening"
        TimingSegment.RECAP -> "recap"
        TimingSegment.ENDING -> "ending"
    }

internal fun isTimingConfirmKey(keyCode: Int): Boolean =
    keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
        keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
