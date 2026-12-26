package com.nuvio.tv.data.livetv

import android.os.SystemClock
import android.util.Log
import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.streams.YouTubeStreamResolver
import com.nuvio.tv.domain.model.LiveCategory
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveSource
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.enabledAddons
import com.nuvio.tv.domain.model.isPlaylist
import com.nuvio.tv.domain.model.liveCategories
import com.nuvio.tv.domain.model.toLiveChannel
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.CatalogRepository
import com.nuvio.tv.domain.repository.StreamRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

data class LiveChannelList(
    val channels: List<LiveChannel> = emptyList(),
    val loading: Boolean = true,
    /** O add-on parou de responder: a lista esta vazia ou pela metade. */
    val failed: Boolean = false
)

/** KALYFLIX: junta os canais que os add-ons instalados oferecem e acha a fonte de cada um. */
@Singleton
class LiveTvRepository @Inject constructor(
    private val addonRepository: AddonRepository,
    private val catalogRepository: CatalogRepository,
    private val streamRepository: StreamRepository,
    private val youTubeStreamResolver: YouTubeStreamResolver,
    private val playlists: LivePlaylistRepository,
    private val epgRepository: LiveEpgRepository
) {
    private class Cached(val channels: List<LiveChannel>, val atMs: Long)

    private val cache = LinkedHashMap<String, Cached>(16, 0.75f, true)

    /** null enquanto os add-ons ainda nao foram lidos. */
    val sources: Flow<List<LiveSource>?> = combine(
        addonRepository.getInstalledAddons(),
        addonRepository.installedAddonsLoaded,
        playlists.sources
    ) { addons, loaded, lists ->
        if (addons.isEmpty() && !loaded) return@combine null
        lists + addons.enabledAddons()
            .map { LiveSource(it.baseUrl, it.displayName, it.liveCategories()) }
            .filter { it.categories.isNotEmpty() }
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    /** Os canais de uma categoria, pagina por pagina; o que ja esta guardado aparece na hora. */
    fun channels(category: LiveCategory): Flow<LiveChannelList> = flow {
        if (category.isPlaylist) {
            emit(playlistChannels(category))
            return@flow
        }
        val cached = synchronized(cache) { cache[category.key] }
        if (cached != null) {
            val fresh = SystemClock.elapsedRealtime() - cached.atMs < FRESH_MS
            emit(LiveChannelList(cached.channels, loading = !fresh))
            if (fresh) return@flow
        }
        val found = LinkedHashMap<String, LiveChannel>()
        var skip = 0
        var failed = false
        while (true) {
            val result = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
                catalogRepository.getCatalog(
                    addonBaseUrl = category.addonBaseUrl,
                    addonId = category.addonId,
                    addonName = category.addonName,
                    catalogId = category.catalogId,
                    catalogName = category.catalogName,
                    type = category.type,
                    skip = skip,
                    skipStep = category.skipStep,
                    extraArgs = category.extraArgs,
                    supportsSkip = category.supportsSkip
                ).first { it !is NetworkResult.Loading }
            }
            val row = (result as? NetworkResult.Success)?.data
            if (row == null) {
                failed = true
                break
            }
            val before = found.size
            row.items.forEach { item -> item.toLiveChannel(category).let { found.putIfAbsent(it.key, it) } }
            val more = row.hasMore && found.size > before && row.nextSkip > skip && found.size < MAX_CHANNELS
            if (!more) {
                if (found.size >= MAX_CHANNELS) Log.w(TAG, "Category cut at ${found.size} channels")
                break
            }
            if (cached == null) emit(LiveChannelList(found.values.toList(), loading = true))
            skip = row.nextSkip
        }
        // Uma recarga que falhou nao apaga a lista que ja estava na tela.
        val channels = if (failed && cached != null && found.size < cached.channels.size) cached.channels else found.values.toList()
        if (!failed) remember(category.key, channels)
        emit(LiveChannelList(channels, loading = false, failed = failed))
    }.flowOn(Dispatchers.IO)

    private suspend fun playlistChannels(category: LiveCategory): LiveChannelList = withContext(Dispatchers.Default) {
        val playlist = playlists.find(category.addonBaseUrl) ?: return@withContext LiveChannelList(loading = false)
        val content = (playlists.load(playlist) as? PlaylistResult.Loaded)?.content
            ?: return@withContext LiveChannelList(loading = false, failed = true)
        val channels = with(LivePlaylistRepository) { content.toLiveChannels(playlist) }
        content.epgUrl?.let { url -> epgRepository.ensureOwnLoaded(playlist.sourceKey, url, channels.mapNotNullTo(HashSet()) { it.epgId }, playlists.client) }
        LiveChannelList(channels, loading = false)
    }

    /** Os primeiros canais de uma categoria, sem percorrer a lista toda; null se o add-on nao respondeu. */
    suspend fun firstPage(category: LiveCategory): List<LiveChannel>? {
        synchronized(cache) { cache[category.key] }?.let { return it.channels }
        val result = withTimeoutOrNull(PAGE_TIMEOUT_MS) {
            catalogRepository.getCatalog(
                addonBaseUrl = category.addonBaseUrl, addonId = category.addonId, addonName = category.addonName,
                catalogId = category.catalogId, catalogName = category.catalogName, type = category.type, skip = 0,
                skipStep = category.skipStep, extraArgs = category.extraArgs, supportsSkip = category.supportsSkip
            ).first { it !is NetworkResult.Loading }
        }
        return (result as? NetworkResult.Success)?.data?.items?.map { it.toLiveChannel(category) }
    }

    private fun remember(key: String, channels: List<LiveChannel>) = synchronized(cache) {
        cache[key] = Cached(channels, SystemClock.elapsedRealtime())
        var total = cache.values.sumOf { it.channels.size }
        val oldest = cache.entries.iterator()
        while (total > MAX_CACHED_CHANNELS && cache.size > 1 && oldest.hasNext()) {
            val entry = oldest.next()
            if (entry.key == key) continue
            total -= entry.value.channels.size
            oldest.remove()
        }
    }

    /** As fontes do canal: primeiro as do add-on dele; sem nenhuma, as dos outros add-ons. */
    suspend fun streams(channel: LiveChannel): List<Stream> {
        if (channel.isPlaylist) return playlists.streams(channel)
        val direct = ownStreams(channel)
        if (direct.isNotEmpty()) return direct
        return withTimeoutOrNull(STREAM_TIMEOUT_MS) {
            streamRepository.getStreamsFromAllAddons(type = channel.type, videoId = channel.id)
                .map { result ->
                    (result as? NetworkResult.Success)?.data.orEmpty().flatMap { it.streams }.filter(::isPlayable)
                }
                .firstOrNull { it.isNotEmpty() }
        }.orEmpty()
    }

    /** So as fontes do add-on do proprio canal. */
    suspend fun ownStreams(channel: LiveChannel): List<Stream> {
        val owner = addonRepository.getInstalledAddons().first().enabledAddons()
            .firstOrNull { it.baseUrl == channel.addonBaseUrl }
        val own = owner?.let {
            withTimeoutOrNull(STREAM_TIMEOUT_MS) { streamRepository.getStreamsFromAddon(it, channel.type, channel.id) }
        }
        return (own as? NetworkResult.Success)?.data.orEmpty().filter(::isPlayable)
    }

    /** A primeira fonte que da para abrir a partir de [from], e a posicao dela. */
    suspend fun firstReady(streams: List<Stream>, from: Int = 0): Pair<Int, Stream>? {
        for (index in from until streams.size) {
            val stream = streams[index]
            val ready = if (stream.youTubeIdToResolve() == null) {
                stream
            } else {
                withTimeoutOrNull(STREAM_TIMEOUT_MS) { youTubeStreamResolver.resolve(stream) }
            }
            if (!ready?.getStreamUrl().isNullOrBlank()) return index to ready!!
        }
        return null
    }

    private fun isPlayable(stream: Stream): Boolean =
        stream.youTubeIdToResolve() != null || (!stream.isExternal() && !stream.getStreamUrl().isNullOrBlank())

    private companion object {
        const val TAG = "LiveTv"
        const val PAGE_TIMEOUT_MS = 15_000L
        const val STREAM_TIMEOUT_MS = 15_000L
        const val FRESH_MS = 10 * 60_000L
        const val MAX_CHANNELS = 5_000
        const val MAX_CACHED_CHANNELS = 8_000
    }
}
