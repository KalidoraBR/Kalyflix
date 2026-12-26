package com.nuvio.tv.ui.screens.livetv

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.data.livetv.LiveChannelList
import com.nuvio.tv.data.livetv.LiveEpgRepository
import com.nuvio.tv.data.livetv.LiveHealthRepository
import com.nuvio.tv.data.livetv.LiveOpenRequest
import com.nuvio.tv.data.livetv.LiveTvPlayback
import com.nuvio.tv.data.livetv.LiveTvRepository
import com.nuvio.tv.data.livetv.LiveTvStore
import com.nuvio.tv.domain.model.LiveCategory
import com.nuvio.tv.domain.model.LiveChannel
import com.nuvio.tv.domain.model.LiveEpg
import com.nuvio.tv.domain.model.LiveHealth
import com.nuvio.tv.domain.model.LiveSection
import com.nuvio.tv.domain.model.LiveSource
import com.nuvio.tv.domain.model.liveSearch
import com.nuvio.tv.domain.model.liveSearchText
import com.nuvio.tv.domain.model.liveSections
import com.nuvio.tv.domain.model.wholeCategories
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

const val LIVE_FAVORITES_KEY = "favorites"
private const val SEARCH_PREFIX = "search:"
private const val RECENTS_PREFIX = "recents:"

/** As linhas "Buscar" e "Recentes" de cada add-on, pelo endereco dele. */
internal fun liveSearchKey(source: LiveSource) = SEARCH_PREFIX + source.addonBaseUrl
internal fun liveRecentsKey(source: LiveSource) = RECENTS_PREFIX + source.addonBaseUrl

@Immutable
data class LiveTvUiState(
    /** null enquanto os add-ons ainda nao foram lidos. */
    val sources: List<LiveSource>? = null,
    /** Endereco do add-on escolhido no filtro; null mostra todos. */
    val sourceFilter: String? = null,
    val timeline: Boolean = false,
    val favorites: Set<String> = emptySet(),
    val selectedKey: String? = null,
    val sections: List<LiveSection> = emptyList(),
    /** Os grupos da categoria escolhida, quando o add-on so os informa canal a canal. */
    val groups: List<LiveGroup> = emptyList(),
    val selectedGroup: String? = null,
    val channelCount: Int = 0,
    /** O texto da busca; vale so enquanto a busca daquele add-on esta aberta. */
    val query: String = "",
    /** Enderecos dos add-ons que ja tem canal recente. */
    val recentSources: Set<String> = emptySet(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val opening: LiveChannel? = null,
    val notice: LiveNotice? = null
) {
    val searching: Boolean get() = selectedKey?.startsWith(SEARCH_PREFIX) == true

    /** As linhas do add-on na coluna da esquerda, na ordem da tela. */
    fun rowKeys(source: LiveSource): List<String> = buildList {
        add(liveSearchKey(source))
        if (source.addonBaseUrl in recentSources) add(liveRecentsKey(source))
        source.categories.forEach { add(it.key) }
    }

    val visibleSources: List<LiveSource>
        get() = sources.orEmpty().let { all -> if (sourceFilter == null) all else all.filter { it.addonBaseUrl == sourceFilter } }
}

@Immutable
data class LiveGroup(val title: String, val count: Int)

@Immutable
data class LiveNotice(@param:StringRes val text: Int, val channelName: String)

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val repository: LiveTvRepository,
    private val store: LiveTvStore,
    private val playback: LiveTvPlayback,
    private val epgRepository: LiveEpgRepository,
    private val healthRepository: LiveHealthRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(LiveTvUiState())
    val uiState: StateFlow<LiveTvUiState> = _uiState.asStateFlow()

    private val _open = Channel<LiveOpenRequest>(Channel.CONFLATED)
    val open: Flow<LiveOpenRequest> = _open.receiveAsFlow()

    val epg: StateFlow<LiveEpg?> = epgRepository.epg

    /** A bolinha de cada add-on ou lista, pelo endereco dele. */
    val health: StateFlow<Map<String, LiveHealth>> = healthRepository.health
    private var healthJob: Job? = null

    private var favorites: List<LiveChannel> = emptyList()
    private var recents: List<LiveChannel> = emptyList()
    private val query = MutableStateFlow("")
    private var allSections: List<LiveSection> = emptyList()
    private var selectJob: Job? = null
    private var openJob: Job? = null
    private var noticeJob: Job? = null
    private var awaitingReturn = false

    init {
        viewModelScope.launch {
            favorites = store.favorites.first()
            val timeline = store.timeline()
            val filter = store.sourceFilter()
            _uiState.update { it.copy(favorites = favorites.keySet(), timeline = timeline, sourceFilter = filter) }
            launch {
                store.favorites.collect { list ->
                    favorites = list
                    _uiState.update { it.copy(favorites = list.keySet()) }
                    if (_uiState.value.selectedKey == LIVE_FAVORITES_KEY) showFavorites()
                }
            }
            launch {
                store.recents.collect { list ->
                    recents = list
                    updateRecentSources()
                    recentsSource(_uiState.value.selectedKey)?.let(::showRecents)
                }
            }
            repository.sources.collect { sources ->
                _uiState.update { state ->
                    val filter = state.sourceFilter?.takeIf { chosen -> sources == null || sources.any { it.addonBaseUrl == chosen } }
                    state.copy(sources = sources, sourceFilter = filter)
                }
                updateRecentSources()
                if (!sources.isNullOrEmpty()) {
                    epgRepository.ensureLoaded()
                    keepOrPickCategory(_uiState.value.visibleSources)
                    checkHealth()
                }
            }
        }
    }

    /** Depois que a guia ja carregou; para enquanto um canal abre, para nao dividir a internet com ele. */
    private fun checkHealth() {
        healthJob?.cancel()
        healthJob = viewModelScope.launch {
            delay(HEALTH_DELAY_MS)
            healthRepository.check(_uiState.value.sources.orEmpty())
        }
    }

    private suspend fun keepOrPickCategory(sources: List<LiveSource>) {
        val keys = sources.flatMap { source -> source.categories.map { it.key } }
        val current = _uiState.value.selectedKey
        if (current == LIVE_FAVORITES_KEY || sources.any { current in _uiState.value.rowKeys(it) }) return
        val last = store.lastCategory()
        val target = when {
            last in keys -> last!!
            favorites.isNotEmpty() -> LIVE_FAVORITES_KEY
            else -> keys.first()
        }
        select(target, remember = false)
    }

    fun select(key: String) = select(key, remember = true)

    /** So os canais de um grupo da categoria aberta; null volta para todos. */
    fun selectGroup(key: String, group: String?) {
        if (_uiState.value.selectedKey != key) return
        _uiState.update { it.copy(selectedGroup = group) }
        applyGroup()
    }

    fun setSourceFilter(baseUrl: String?) {
        // Com os Favoritos abertos, o add-on ja escolhido ainda leva aos canais dele.
        if (_uiState.value.sourceFilter == baseUrl && (baseUrl == null || _uiState.value.selectedKey != LIVE_FAVORITES_KEY)) return
        _uiState.update { it.copy(sourceFilter = baseUrl) }
        viewModelScope.launch { store.setSourceFilter(baseUrl) }
        val state = _uiState.value
        val keys = state.visibleSources.flatMap(state::rowKeys)
        // Escolher um add-on leva aos canais dele; voltar para todos nao tira a pessoa de onde esta.
        if (state.selectedKey == LIVE_FAVORITES_KEY && baseUrl == null) {
            showFavorites()
        } else if (state.selectedKey !in keys) {
            val source = state.visibleSources.firstOrNull() ?: return
            // Quem esta na busca continua nela, agora com os canais do outro add-on e o campo vazio.
            if (state.searching) select(liveSearchKey(source)) else source.categories.firstOrNull()?.let { select(it.key) }
        }
    }

    fun setTimeline(on: Boolean) {
        if (_uiState.value.timeline == on) return
        _uiState.update { it.copy(timeline = on) }
        viewModelScope.launch { store.setTimeline(on) }
    }

    private fun select(key: String, remember: Boolean) {
        if (_uiState.value.selectedKey == key) {
            if (_uiState.value.selectedGroup != null) selectGroup(key, null)
            return
        }
        selectJob?.cancel()
        val category = category(key)
        val searched = searchSource(key)
        val recent = recentsSource(key)
        allSections = emptyList()
        query.value = ""
        _uiState.update {
            it.copy(
                selectedKey = key, selectedGroup = null, groups = emptyList(), sections = emptyList(), channelCount = 0,
                loading = category != null || searched != null, failed = false, query = ""
            )
        }
        selectJob = viewModelScope.launch {
            if (remember && searched == null && recent == null) launch { store.setLastCategory(key) }
            when {
                category != null -> load(category)
                searched != null -> search(searched)
                recent != null -> showRecents(recent)
                else -> showFavorites()
            }
        }
    }

    fun setQuery(text: String) {
        if (!_uiState.value.searching) return
        query.value = text
        _uiState.update { it.copy(query = text) }
    }

    private class Pool(val channels: List<LiveChannel>, val loading: Boolean, val failed: Boolean)

    /** So os canais deste add-on, conforme as listas dele chegam. */
    private suspend fun search(source: LiveSource) {
        val names = HashMap<String, String>()
        @OptIn(FlowPreview::class)
        val typed = query.debounce { if (it.isBlank()) 0L else SEARCH_DELAY_MS }
        combine(pool(source).conflate(), typed) { pool, text ->
            LiveChannelList(
                liveSearch(pool.channels, text) { channel -> names.getOrPut(channel.key) { liveSearchText(channel.name) } },
                pool.loading, pool.failed
            )
        }
            .flowOn(Dispatchers.Default)
            .conflate()
            .collect { publish(it, liveSections(it.channels, splitByGroup = false)) }
    }

    private fun pool(source: LiveSource): Flow<Pool> = channelFlow {
        val categories = source.wholeCategories()
        val parts = arrayOfNulls<LiveChannelList>(categories.size)
        val turns = Semaphore(SEARCH_PARALLEL)
        val lock = Mutex()
        categories.forEachIndexed { index, category ->
            launch {
                turns.withPermit {
                    repository.channels(category).collect { list ->
                        lock.withLock {
                            parts[index] = list
                            send(
                                Pool(
                                    parts.flatMap { it?.channels.orEmpty() }.distinctBy { it.key },
                                    loading = parts.any { it == null || it.loading },
                                    failed = parts.any { it?.failed == true }
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    private fun source(key: String?, prefix: String): LiveSource? =
        key?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)
            ?.let { url -> _uiState.value.sources.orEmpty().firstOrNull { it.addonBaseUrl == url } }

    private fun searchSource(key: String?) = source(key, SEARCH_PREFIX)

    private fun recentsSource(key: String?) = source(key, RECENTS_PREFIX)

    /** O endereco do add-on muda quando ele e reconfigurado; ai quem diz de quem e o canal e o nome. */
    private fun recentsOf(source: LiveSource): List<LiveChannel> {
        val current = _uiState.value.sources.orEmpty().mapTo(HashSet()) { it.addonBaseUrl }
        return recents.filter {
            it.addonBaseUrl == source.addonBaseUrl || (it.addonBaseUrl !in current && it.addonName == source.name)
        }.distinctBy { it.key }
    }

    private fun updateRecentSources() {
        val found = _uiState.value.sources.orEmpty().filter { recentsOf(it).isNotEmpty() }.mapTo(HashSet()) { it.addonBaseUrl }
        _uiState.update { it.copy(recentSources = found) }
    }

    private fun showRecents(source: LiveSource) {
        val list = recentsOf(source)
        publish(LiveChannelList(list, loading = false), liveSections(list, splitByGroup = false))
    }

    private suspend fun load(category: LiveCategory) {
        repository.channels(category)
            .map { it to liveSections(it.channels, splitByGroup = !category.isGenre) }
            .flowOn(Dispatchers.Default)
            .conflate()
            .collect { (list, sections) -> publish(list, sections) }
    }

    private fun showFavorites() {
        val filter = _uiState.value.sourceFilter
        val name = _uiState.value.sources?.firstOrNull { it.addonBaseUrl == filter }?.name
        // O endereco do add-on muda quando ele e reconfigurado; o nome nao.
        val list = if (filter == null) favorites else favorites.filter { it.addonBaseUrl == filter || it.addonName == name }
        publish(LiveChannelList(list, loading = false), liveSections(list, splitByGroup = false))
    }

    private fun publish(list: LiveChannelList, sections: List<LiveSection>) {
        allSections = sections
        _uiState.update { it.copy(loading = list.loading, failed = list.failed) }
        applyGroup()
    }

    private fun applyGroup() {
        val all = allSections
        _uiState.update { state ->
            val shown = state.selectedGroup?.let { group -> all.filter { it.title == group } }?.ifEmpty { null } ?: all
            state.copy(
                sections = shown,
                channelCount = shown.sumOf { it.channels.size },
                groups = if (all.size > 1 && !hasGenreRows(state.selectedKey)) {
                    all.mapNotNull { section -> section.title?.let { LiveGroup(it, section.channels.size) } }
                } else {
                    emptyList()
                }
            )
        }
        _uiState.value.selectedKey?.takeIf { category(it) != null || searchSource(it) != null }?.let { playback.updateChannels(it, order()) }
    }

    fun retry() {
        val key = _uiState.value.selectedKey ?: return
        val category = category(key)
        val searched = searchSource(key)
        if (category == null && searched == null) return
        selectJob?.cancel()
        _uiState.update { it.copy(loading = true, failed = false) }
        selectJob = viewModelScope.launch { if (category != null) load(category) else search(searched!!) }
    }

    fun openChannel(channel: LiveChannel) {
        val listKey = _uiState.value.selectedKey ?: return
        openJob?.cancel()
        healthJob?.cancel()
        noticeJob?.cancel()
        _uiState.update { it.copy(opening = channel, notice = null) }
        openJob = viewModelScope.launch {
            val streams = repository.streams(channel)
            val ready = repository.firstReady(streams)
            _uiState.update { it.copy(opening = null) }
            if (ready == null) {
                notice(R.string.live_tv_no_signal, channel)
                checkHealth()
            } else {
                playback.start(listKey, order(), channel, streams, ready.first)
                awaitingReturn = true
                _open.send(LiveOpenRequest(channel, ready.second))
            }
        }
    }

    fun cancelOpening() {
        openJob?.cancel()
        _uiState.update { it.copy(opening = null) }
        checkHealth()
    }

    fun toggleFavorite(channel: LiveChannel) {
        viewModelScope.launch {
            val added = store.toggleFavorite(channel)
            notice(if (added) R.string.live_tv_favorite_added else R.string.live_tv_favorite_removed, channel)
        }
    }

    /** O canal que ficou no ar por ultimo, uma vez, ao voltar do player. */
    fun takeReturnChannel(): String? {
        if (!awaitingReturn) return null
        awaitingReturn = false
        checkHealth()
        return playback.session?.playing?.key
    }

    private fun notice(@StringRes text: Int, channel: LiveChannel) {
        noticeJob?.cancel()
        _uiState.update { it.copy(notice = LiveNotice(text, channel.name)) }
        noticeJob = viewModelScope.launch {
            delay(NOTICE_MS)
            _uiState.update { it.copy(notice = null) }
        }
    }

    /** O catalogo que ja declara os generos tem uma linha para cada um; repetir os grupos confundiria. */
    private fun hasGenreRows(key: String?): Boolean {
        val category = key?.let(::category) ?: return false
        return _uiState.value.sources.orEmpty().any { source ->
            source.addonBaseUrl == category.addonBaseUrl &&
                source.categories.any { it.isGenre && it.catalogId == category.catalogId && it.type == category.type }
        }
    }

    private fun order(): List<LiveChannel> = _uiState.value.sections.flatMap { it.channels }

    private fun category(key: String): LiveCategory? =
        _uiState.value.sources.orEmpty().firstNotNullOfOrNull { source -> source.categories.firstOrNull { it.key == key } }

    private fun List<LiveChannel>.keySet(): Set<String> = mapTo(HashSet()) { it.key }

    private companion object {
        const val HEALTH_DELAY_MS = 2_500L
        const val NOTICE_MS = 3_500L
        const val SEARCH_DELAY_MS = 250L
        const val SEARCH_PARALLEL = 3
    }
}
