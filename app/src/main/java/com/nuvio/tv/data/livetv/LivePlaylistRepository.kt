package com.nuvio.tv.data.livetv

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.R
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveHealth
import com.nuvio.tv.domain.model.LiveHealthState
import com.nuvio.tv.domain.model.LivePlaylist
import com.nuvio.tv.domain.model.LivePlaylistKind
import com.nuvio.tv.domain.model.LiveSource
import com.nuvio.tv.domain.model.PlaylistChannel
import com.nuvio.tv.domain.model.ProxyHeaders
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.XTREAM_ID_PREFIX
import com.nuvio.tv.domain.model.XtreamAccount
import com.nuvio.tv.domain.model.XtreamAccountState
import com.nuvio.tv.domain.model.parseM3u
import com.nuvio.tv.domain.model.parseXtreamAccount
import com.nuvio.tv.domain.model.parseXtreamCategories
import com.nuvio.tv.domain.model.parseXtreamChannels
import com.nuvio.tv.domain.model.toLiveChannel
import com.nuvio.tv.domain.model.toLiveSource
import com.nuvio.tv.domain.model.xtreamApi
import com.nuvio.tv.domain.model.xtreamEpgUrl
import com.nuvio.tv.domain.model.xtreamStreamUrls
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.Reader
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaylistError { NO_ANSWER, REFUSED, EXPIRED, NOT_A_LIST, EMPTY }

private class PlaylistException(val error: PlaylistError) : Exception(error.name)

class PlaylistContent(val channels: List<PlaylistChannel>, val epgUrl: String?, val total: Int) {
    val byId: Map<String, PlaylistChannel> = channels.associateBy { it.id }
    val loadedAt: Long = SystemClock.elapsedRealtime()
}

sealed interface PlaylistResult {
    class Loaded(val content: PlaylistContent) : PlaylistResult
    class Failed(val error: PlaylistError) : PlaylistResult
}

/** KALYFLIX: as listas de IPTV da pessoa, por perfil. Nada aqui escreve endereco ou senha no registro. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LivePlaylistRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val listsKey = stringPreferencesKey("playlists")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(LivePlaylist.serializer())
    private val locks = HashMap<String, Mutex>()
    private val contents = HashMap<String, PlaylistContent>()

    /**
     * Cliente proprio de proposito: o do app anota os enderecos visitados nos relatorios de erro, e
     * aqui o endereco carrega a senha da pessoa.
     */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
            .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", USER_AGENT).build()) }
            .build()
    }

    val playlists: Flow<List<LivePlaylist>> = profileManager.activeProfileId
        .flatMapLatest { factory.get(it, FEATURE).data }
        .map { prefs -> prefs[listsKey]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty() }
        .distinctUntilChanged()

    val sources: Flow<List<LiveSource>> = playlists.map { lists ->
        lists.map { it.toLiveSource(context.getString(R.string.live_tv_all_channels)) }
    }

    suspend fun add(playlist: LivePlaylist) = edit { it + playlist }

    suspend fun remove(id: String) {
        edit { lists -> lists.filterNot { it.id == id } }
        synchronized(contents) { contents.keys.removeAll { it.startsWith("$id|") } }
    }

    private suspend fun edit(change: (List<LivePlaylist>) -> List<LivePlaylist>) {
        factory.get(profileManager.activeProfileId.value, FEATURE).edit { prefs ->
            val current = prefs[listsKey]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
            prefs[listsKey] = json.encodeToString(serializer, change(current))
        }
    }

    suspend fun find(sourceKey: String): LivePlaylist? = playlists.first().firstOrNull { it.sourceKey == sourceKey }

    /** Os canais da lista; o que foi baixado ha pouco e reaproveitado. */
    suspend fun load(playlist: LivePlaylist, force: Boolean = false): PlaylistResult = withContext(Dispatchers.IO) {
        val key = playlist.id + "|" + playlist.hashCode()
        val lock = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
        lock.withLock {
            val known = synchronized(contents) { contents[key] }
            if (!force && known != null && SystemClock.elapsedRealtime() - known.loadedAt < FRESH_MS) {
                return@withLock PlaylistResult.Loaded(known)
            }
            try {
                val content = runInterruptible {
                    when (playlist.kind) {
                        LivePlaylistKind.M3U -> downloadM3u(playlist)
                        LivePlaylistKind.XTREAM -> downloadXtream(playlist)
                    }
                }
                if (content.channels.isEmpty()) throw PlaylistException(PlaylistError.EMPTY)
                synchronized(contents) { contents[key] = content }
                Log.i(TAG, "Playlist ready: ${content.channels.size} of ${content.total} channels")
                PlaylistResult.Loaded(content)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A mensagem do erro pode conter o endereco: so o tipo dele vai para o registro.
                Log.w(TAG, "Playlist failed: ${(error as? PlaylistException)?.error ?: error.javaClass.simpleName}")
                PlaylistResult.Failed((error as? PlaylistException)?.error ?: PlaylistError.NO_ANSWER)
            }
        }
    }

    private fun downloadM3u(playlist: LivePlaylist): PlaylistContent = open(playlist.url) { reader ->
        val result = parseM3u(reader, playlist.url, MAX_CHANNELS) ?: throw PlaylistException(PlaylistError.NOT_A_LIST)
        PlaylistContent(result.channels, result.epgUrl, result.total)
    }

    private fun downloadXtream(playlist: LivePlaylist): PlaylistContent {
        val account = account(playlist)
        when (account.state) {
            XtreamAccountState.REFUSED -> throw PlaylistException(PlaylistError.REFUSED)
            XtreamAccountState.EXPIRED -> throw PlaylistException(PlaylistError.EXPIRED)
            else -> Unit
        }
        // Sem as categorias os canais ainda servem, so que numa lista unica.
        val categories = runCatching { open(playlist.xtreamApi("get_live_categories"), ::parseXtreamCategories) }.getOrDefault(emptyMap())
        val channels = open(playlist.xtreamApi("get_live_streams")) { reader ->
            readJson { parseXtreamChannels(reader, categories, MAX_CHANNELS) { playlist.xtreamStreamUrls(it, account.formats) } }
        } ?: throw PlaylistException(PlaylistError.NOT_A_LIST)
        return PlaylistContent(channels, playlist.xtreamEpgUrl(), channels.size)
    }

    private fun account(playlist: LivePlaylist): XtreamAccount =
        open(playlist.xtreamApi(null)) { reader -> readJson { parseXtreamAccount(reader, System.currentTimeMillis()) } }
            ?: throw PlaylistException(PlaylistError.NOT_A_LIST)

    /** Uma pagina de erro no lugar do JSON nao e falta de resposta. */
    private inline fun <T> readJson(read: () -> T): T = try {
        read()
    } catch (error: com.google.gson.stream.MalformedJsonException) {
        throw PlaylistException(PlaylistError.NOT_A_LIST)
    } catch (error: IllegalStateException) {
        throw PlaylistException(PlaylistError.NOT_A_LIST)
    }

    private inline fun <T> open(url: String, read: (Reader) -> T): T =
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            when (response.code) {
                401, 403 -> throw PlaylistException(PlaylistError.REFUSED)
                404 -> throw PlaylistException(PlaylistError.NOT_A_LIST)
                !in 200..299 -> throw PlaylistException(PlaylistError.NO_ANSWER)
            }
            read(gunzipIfNeeded(response.body.byteStream()).reader().buffered(64 * 1024))
        }

    /** As fontes de um canal da lista. */
    suspend fun streams(channel: LiveChannel): List<Stream> {
        val playlist = find(channel.addonBaseUrl) ?: return emptyList()
        val known = synchronized(contents) { contents[playlist.id + "|" + playlist.hashCode()] }?.byId?.get(channel.id)
        val entry = known ?: if (playlist.kind == LivePlaylistKind.XTREAM && channel.id.startsWith(XTREAM_ID_PREFIX)) {
            // O endereco sai so da conta: um favorito abre sem baixar a lista inteira.
            PlaylistChannel(
                channel.id, channel.name, null, null, null, playlist.xtreamStreamUrls(channel.id.removePrefix(XTREAM_ID_PREFIX))
            )
        } else {
            (load(playlist) as? PlaylistResult.Loaded)?.content?.byId?.get(channel.id)
        }
        return entry?.urls.orEmpty().mapIndexed { index, url ->
            Stream(
                name = playlist.name + if (index > 0) " ${index + 1}" else "", title = channel.name, description = null, url = url,
                ytId = null, infoHash = null, fileIdx = null, externalUrl = null,
                behaviorHints = entry!!.headers.takeIf { it.isNotEmpty() }?.let {
                    StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = ProxyHeaders(it, null))
                },
                addonName = playlist.name, addonLogo = null
            )
        }
    }

    /**
     * Nas listas a bolinha vem da conta ou da propria lista: testar canais gastaria a unica tela que
     * muitas assinaturas permitem.
     */
    suspend fun health(playlist: LivePlaylist): LiveHealth = withContext(Dispatchers.IO) {
        if (playlist.kind == LivePlaylistKind.XTREAM) {
            val state = try {
                runInterruptible { account(playlist).state }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                null
            }
            LiveHealth(
                when (state) {
                    XtreamAccountState.ACTIVE -> LiveHealthState.ONLINE
                    XtreamAccountState.FULL -> LiveHealthState.PARTIAL
                    else -> LiveHealthState.OFFLINE
                }
            )
        } else {
            LiveHealth(if (load(playlist) is PlaylistResult.Loaded) LiveHealthState.ONLINE else LiveHealthState.OFFLINE)
        }
    }

    companion object {
        private const val FEATURE = "live_playlists"
        private const val TAG = "LivePlaylist"
        private const val USER_AGENT = "Kalyflix"
        private const val FRESH_MS = 30 * 60_000L
        private const val MAX_CHANNELS = 10_000

        fun PlaylistContent.toLiveChannels(playlist: LivePlaylist): List<LiveChannel> = channels.map { it.toLiveChannel(playlist) }

        internal fun gunzipIfNeeded(stream: InputStream): InputStream {
            val input = BufferedInputStream(stream, 64 * 1024)
            input.mark(2)
            val gzip = input.read() == 0x1f && input.read() == 0x8b
            input.reset()
            return if (gzip) GZIPInputStream(input, 64 * 1024) else input
        }
    }
}
