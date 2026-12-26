package com.nuvio.tv.data.livetv

import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.domain.model.LiveHealth
import com.nuvio.tv.domain.model.LiveHealthState
import com.nuvio.tv.domain.model.LiveSource
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.isPlaylist
import com.nuvio.tv.domain.model.liveHealthOf
import com.nuvio.tv.domain.model.liveSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * KALYFLIX: a bolinha do filtro. No Legacy ela so diz se a lista do add-on respondeu; aqui alguns canais
 * de amostra tambem sao abertos, porque uma lista pode responder com todos os canais fora do ar.
 */
@Singleton
class LiveHealthRepository @Inject constructor(
    private val repository: LiveTvRepository,
    private val playlists: LivePlaylistRepository
) {
    private val _health = MutableStateFlow<Map<String, LiveHealth>>(emptyMap())
    val health: StateFlow<Map<String, LiveHealth>> = _health.asStateFlow()

    private val checkedAt = HashMap<String, Long>()
    private val probeClient by lazy {
        playlists.client.newBuilder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(9, TimeUnit.SECONDS).build()
    }

    /** Dois add-ons por vez e poucos canais de cada um, para nao disputar a internet com a guia. */
    suspend fun check(sources: List<LiveSource>) = coroutineScope {
        val keys = sources.mapTo(HashSet()) { it.addonBaseUrl }
        _health.update { all -> all.filterKeys { it in keys } }
        val gate = Semaphore(2)
        sources.filterNot(::isFresh).forEach { source ->
            launch {
                gate.withPermit {
                    val key = source.addonBaseUrl
                    val previous = _health.value[key]
                    if (previous == null) _health.update { it + (key to LiveHealth(LiveHealthState.CHECKING)) }
                    try {
                        val result = if (source.isPlaylist) {
                            playlists.find(key)?.let { playlists.health(it) } ?: return@withPermit
                        } else {
                            sample(source)
                        }
                        synchronized(checkedAt) { checkedAt[key] = SystemClock.elapsedRealtime() }
                        _health.update { it + (key to result) }
                        Log.i(TAG, "Source health ${result.state} ${result.working}/${result.tested}")
                    } catch (error: CancellationException) {
                        // Interrompido no meio: volta ao que se sabia.
                        _health.update { if (previous == null) it - key else it + (key to previous) }
                        throw error
                    }
                }
            }
        }
    }

    private fun isFresh(source: LiveSource): Boolean = synchronized(checkedAt) {
        val at = checkedAt[source.addonBaseUrl] ?: return false
        source.addonBaseUrl in _health.value && SystemClock.elapsedRealtime() - at < FRESH_MS
    }

    private suspend fun sample(source: LiveSource): LiveHealth = coroutineScope {
        val channels = source.categories.take(2).firstNotNullOfOrNull { category ->
            repository.firstPage(category)?.takeIf { it.isNotEmpty() }
        } ?: return@coroutineScope LiveHealth(LiveHealthState.OFFLINE)
        val picked = liveSample(channels, SAMPLE)
        val gate = Semaphore(2)
        val working = picked.map { channel ->
            async { gate.withPermit { repository.ownStreams(channel).take(SOURCES_PER_CHANNEL).any { opens(it) } } }
        }.awaitAll().count { it }
        liveHealthOf(working, picked.size)
    }

    /** A fonte responde com video ou lista de video, e nao com uma pagina de erro. */
    private suspend fun opens(stream: Stream): Boolean = withContext(Dispatchers.IO) {
        val url = stream.getStreamUrl() ?: return@withContext stream.youTubeIdToResolve() != null
        if (!url.startsWith("http", true)) return@withContext true
        try {
            runInterruptible {
                val request = Request.Builder().url(url)
                stream.behaviorHints?.proxyHeaders?.request.orEmpty().forEach { (name, value) -> request.header(name, value) }
                probeClient.newCall(request.build()).execute().use { response ->
                    if (!response.isSuccessful) return@use false
                    val source = response.body.source()
                    source.request(PROBE_BYTES)
                    val start = source.buffer.snapshot(minOf(source.buffer.size, PROBE_BYTES).toInt()).utf8().trimStart('\uFEFF', ' ', '\n', '\r')
                    start.isNotEmpty() && !start.startsWith("<") && !start.startsWith("{")
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            false
        }
    }

    private companion object {
        const val TAG = "LiveHealth"
        const val FRESH_MS = 10 * 60_000L
        const val SAMPLE = 5
        const val SOURCES_PER_CHANNEL = 2
        const val PROBE_BYTES = 64L
    }
}
