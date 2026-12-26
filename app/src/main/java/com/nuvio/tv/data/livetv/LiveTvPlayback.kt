package com.nuvio.tv.data.livetv

import com.nuvio.tv.domain.model.LIVE_PLAYBACK_TYPE
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.Stream
import javax.inject.Inject
import javax.inject.Singleton

/** O canal que vai abrir e a fonte escolhida para ele. */
data class LiveOpenRequest(val channel: LiveChannel, val stream: Stream)

/**
 * KALYFLIX: o que a guia e o player precisam dividir: o canal no ar, a lista em que cima e baixo
 * andam e as fontes que ainda podem ser tentadas. So a thread da tela escreve aqui.
 */
@Singleton
class LiveTvPlayback @Inject constructor() {
    class Session(
        val listKey: String,
        var channels: List<LiveChannel>,
        var playing: LiveChannel,
        var streams: List<Stream>,
        var streamIndex: Int
    )

    var session: Session? = null
        private set

    fun start(listKey: String, channels: List<LiveChannel>, playing: LiveChannel, streams: List<Stream>, index: Int) {
        session = Session(listKey, channels, playing, streams, index)
    }

    /** A lista terminou de carregar com o canal ja no ar. */
    fun updateChannels(listKey: String, channels: List<LiveChannel>) {
        session?.takeIf { it.listKey == listKey && channels.isNotEmpty() }?.channels = channels
    }

    /** null quando o que o player abriu nao veio da guia. */
    fun sessionFor(contentType: String?, videoId: String?): Session? =
        session?.takeIf { contentType == LIVE_PLAYBACK_TYPE && it.playing.id == videoId }
}
