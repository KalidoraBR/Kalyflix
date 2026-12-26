package com.nuvio.tv.ui.screens.player

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nuvio.tv.data.livetv.LiveEpgRepository
import com.nuvio.tv.data.livetv.LiveOpenRequest
import com.nuvio.tv.data.livetv.LiveTvPlayback
import com.nuvio.tv.data.livetv.LiveTvRepository
import com.nuvio.tv.data.livetv.LiveTvStore
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.liveZapTarget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal enum class LiveZapStatus { PLAYING, SWITCHING, NO_SIGNAL, RECOVERING }

internal data class LiveZapUi(
    val channel: LiveChannel,
    val number: Int,
    val status: LiveZapStatus,
    /** Muda a cada aperto, para a faixa recomecar a contar o tempo na tela. */
    val stamp: Int
)

/**
 * KALYFLIX: trocar de canal dentro do player. O canal atual segue no ar enquanto a pessoa aperta;
 * a troca so acontece quando ela para, e um canal sem sinal deixa o atual como esta.
 */
internal class LiveZapController(
    private val session: LiveTvPlayback.Session,
    private val playback: LiveTvPlayback,
    private val repository: LiveTvRepository,
    private val store: LiveTvStore,
    epgRepository: LiveEpgRepository,
    private val scope: CoroutineScope,
    private val playStream: (Stream) -> Unit
) {
    /** O canal deste player. Quem troca de canal abre outro player. */
    val playing: LiveChannel = session.playing

    private var target: LiveChannel = playing
    private var job: Job? = null
    private var sourceJob: Job? = null
    private var leaving = false
    private var stamp = 0
    private var streamIndex = session.streamIndex
    private val streams = session.streams
    private var started = false
    private var reconnectedAt = 0L

    val channels: List<LiveChannel> get() = session.channels
    val epg: StateFlow<LiveEpg?> = epgRepository.epg

    /** A lista de canais por cima do video. */
    var listOpen by mutableStateOf(false)
        private set

    init {
        epgRepository.ensureLoaded()
        // Todo canal que vai ao ar passa por aqui, aberto pela guia ou trocado no player.
        scope.launch { store.addRecent(playing) }
    }

    private val _ui = MutableStateFlow(LiveZapUi(playing, numberOf(playing), LiveZapStatus.PLAYING, 0))
    val ui: StateFlow<LiveZapUi> = _ui.asStateFlow()

    private val _open = Channel<LiveOpenRequest>(Channel.CONFLATED)
    val open: Flow<LiveOpenRequest> = _open.receiveAsFlow()

    val favorite: StateFlow<Boolean> = store.favorites
        .map { list -> list.any { it.key == playing.key } }
        .stateIn(scope, SharingStarted.Eagerly, false)

    val number: Int get() = numberOf(playing)

    fun zap(steps: Int) {
        if (leaving) return
        tune(liveZapTarget(session.channels, target.key, steps) ?: return, SETTLE_MS)
    }

    fun openList() {
        if (session.channels.isNotEmpty()) listOpen = true
    }

    /** true quando a lista estava aberta. */
    fun closeList(): Boolean = listOpen.also { listOpen = false }

    fun pick(channel: LiveChannel) {
        listOpen = false
        if (!leaving) tune(channel, 0L)
    }

    private fun tune(channel: LiveChannel, waitMs: Long) {
        target = channel
        show(target, if (target.key == playing.key) LiveZapStatus.PLAYING else LiveZapStatus.SWITCHING)
        job?.cancel()
        if (target.key == playing.key) return
        job = scope.launch {
            delay(waitMs)
            val found = repository.streams(channel)
            val ready = repository.firstReady(found)
            if (ready == null) {
                show(channel, LiveZapStatus.NO_SIGNAL)
            } else {
                leaving = true
                playback.start(session.listKey, session.channels, channel, found, ready.first)
                _open.send(LiveOpenRequest(channel, ready.second))
            }
        }
    }

    /** A imagem esta no ar. */
    fun onPlaying() {
        started = true
        if (_ui.value.status == LiveZapStatus.RECOVERING) show(playing, LiveZapStatus.PLAYING)
    }

    /**
     * A fonte falhou ou travou. A que ja estava no ar e religada uma vez, porque transmissao cai e volta;
     * depois disso, ou se nem abriu, vem a proxima. false quando nao ha mais o que tentar.
     */
    fun recover(): Boolean {
        if (leaving || sourceJob?.isActive == true) return true
        val now = SystemClock.elapsedRealtime()
        val reconnect = started && (reconnectedAt == 0L || now - reconnectedAt > RECONNECT_AGAIN_MS)
        val from = if (reconnect) streamIndex else streamIndex + 1
        if (from >= minOf(streams.size, MAX_SOURCES)) return false
        if (reconnect) reconnectedAt = now
        started = false
        Log.i(TAG, "Live source ${streamIndex + 1}/${streams.size} stopped, trying ${from + 1}")
        if (_ui.value.status != LiveZapStatus.SWITCHING) show(playing, LiveZapStatus.RECOVERING)
        sourceJob = scope.launch {
            val next = repository.firstReady(streams, from)
            streamIndex = next?.first ?: streams.size
            if (leaving) return@launch
            if (next != null) playStream(next.second) else show(playing, LiveZapStatus.NO_SIGNAL)
        }
        return true
    }

    fun toggleFavorite() {
        scope.launch { store.toggleFavorite(playing) }
    }

    private fun show(channel: LiveChannel, status: LiveZapStatus) {
        _ui.value = LiveZapUi(channel, numberOf(channel), status, ++stamp)
    }

    private fun numberOf(channel: LiveChannel): Int = session.channels.indexOfFirst { it.key == channel.key } + 1

    private companion object {
        const val SETTLE_MS = 600L
        const val MAX_SOURCES = 6
        const val RECONNECT_AGAIN_MS = 60_000L
        const val TAG = "LiveZap"
    }
}

/** Cima e CH+ vao para o proximo canal, baixo e CH- para o anterior; esquerda abre a lista; OK e direita, os controles. */
internal fun PlayerViewModel.onLiveKey(event: KeyEvent, controlsVisible: Boolean, failed: Boolean): Boolean {
    val zap = liveZap ?: return false
    if (zap.listOpen) return false
    val steps = when (event.keyCode) {
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> 1
        KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> -1
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            if (controlsVisible || failed) return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) zap.openList() else onEvent(PlayerEvent.OnToggleControls)
            }
            return true
        }
        else -> return false
    }
    if (event.action == KeyEvent.ACTION_DOWN) {
        if (controlsVisible) hideControls()
        zap.zap(steps)
    }
    return true
}
