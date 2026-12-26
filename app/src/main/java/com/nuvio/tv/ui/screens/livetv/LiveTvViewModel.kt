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
import com.nuvio.tv.domain.model.liveSections
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

const val LIVE_FAVORITES_KEY = "favorites"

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
    val loading: Boolean = true,
    val failed: Boolean = false,
    val opening: LiveChannel? = null,
    val notice: LiveNotice? = null
) {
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
            repository.sources.collect { sources ->
                _uiState.update { state ->
                    val filter = state.sourceFilter?.takeIf { chosen -> sources == null || sources.any { it.addonBaseUrl == chosen } }
                    state.copy(sources = sources, sourceFilter = filter)
                }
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
        if (current == LIVE_FAVORITES_KEY || current in keys) return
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
        val keys = state.visibleSources.flatMap { source -> source.categories.map { it.key } }
        // Escolher um add-on leva aos canais dele; voltar para todos nao tira a pessoa de onde esta.
        if (state.selectedKey == LIVE_FAVORITES_KEY && baseUrl == null) {
            showFavorites()
        } else if (state.selectedKey !in keys) {
            keys.firstOrNull()?.let(::select)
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
        allSections = emptyList()
        _uiState.update {
            it.copy(
                selectedKey = key, selectedGroup = null, groups = emptyList(), sections = emptyList(), channelCount = 0,
                loading = category != null, failed = false
            )
        }
        selectJob = viewModelScope.launch {
            if (remember) launch { store.setLastCategory(key) }
            if (category == null) {
                showFavorites()
            } else {
                load(category)
            }
        }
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
        _uiState.value.selectedKey?.takeIf { it != LIVE_FAVORITES_KEY }?.let { playback.updateChannels(it, order()) }
    }

    fun retry() {
        val category = _uiState.value.selectedKey?.let(::category) ?: return
        selectJob?.cancel()
        _uiState.update { it.copy(loading = true, failed = false) }
        selectJob = viewModelScope.launch { load(category) }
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
    }
}
