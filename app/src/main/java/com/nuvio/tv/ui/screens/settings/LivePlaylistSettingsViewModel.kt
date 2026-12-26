package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.core.server.LivePlaylistConfigServer
import com.nuvio.tv.data.livetv.LivePlaylistRepository
import com.nuvio.tv.data.livetv.PlaylistError
import com.nuvio.tv.data.livetv.PlaylistResult
import com.nuvio.tv.domain.model.LivePlaylist
import com.nuvio.tv.domain.model.LivePlaylistKind
import com.nuvio.tv.domain.model.normalizePlaylistUrl
import com.nuvio.tv.domain.model.normalizeXtreamServer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import javax.inject.Inject

/** Uma lista e o que se sabe dela: quantos canais, ou por que nao carregou. */
data class PlaylistRow(val playlist: LivePlaylist, val channels: Int? = null, val error: PlaylistError? = null)

data class LivePlaylistUiState(
    val rows: List<PlaylistRow> = emptyList(),
    val checking: Boolean = false,
    @param:StringRes val formError: Int? = null,
    /** O endereco e valido mas nao carregou agora: a pessoa pode guardar mesmo assim. */
    val canForce: Boolean = false,
    val qrUrl: String? = null,
    val qrBitmap: Bitmap? = null,
    @param:StringRes val qrError: Int? = null
)

@StringRes
internal fun PlaylistError.message(): Int = when (this) {
    PlaylistError.NO_ANSWER -> R.string.live_list_error_no_answer
    PlaylistError.REFUSED -> R.string.live_list_error_refused
    PlaylistError.EXPIRED -> R.string.live_list_error_expired
    PlaylistError.NOT_A_LIST -> R.string.live_list_error_not_a_list
    PlaylistError.EMPTY -> R.string.live_list_error_empty
}

@HiltViewModel
class LivePlaylistSettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val repository: LivePlaylistRepository
) : ViewModel() {
    private val _uiState = MutableStateFlow(LivePlaylistUiState())
    val uiState: StateFlow<LivePlaylistUiState> = _uiState.asStateFlow()

    private var saveJob: Job? = null
    private var server: LivePlaylistConfigServer? = null

    init {
        viewModelScope.launch {
            repository.playlists.collect { lists ->
                val known = _uiState.value.rows.associateBy { it.playlist }
                _uiState.update { state -> state.copy(rows = lists.map { known[it] ?: PlaylistRow(it) }) }
                lists.filter { known[it] == null }.forEach { refresh(it, force = false) }
            }
        }
    }

    fun refresh(playlist: LivePlaylist, force: Boolean = true) {
        show(PlaylistRow(playlist))
        viewModelScope.launch {
            show(
                when (val result = repository.load(playlist, force)) {
                    is PlaylistResult.Loaded -> PlaylistRow(playlist, channels = result.content.channels.size)
                    is PlaylistResult.Failed -> PlaylistRow(playlist, error = result.error)
                }
            )
        }
    }

    private fun show(row: PlaylistRow) = _uiState.update { state ->
        state.copy(rows = state.rows.map { if (it.playlist.id == row.playlist.id) row else it })
    }

    fun remove(playlist: LivePlaylist) {
        viewModelScope.launch { repository.remove(playlist.id) }
    }

    fun clearForm() {
        saveJob?.cancel()
        _uiState.update { it.copy(checking = false, formError = null, canForce = false) }
    }

    fun save(kind: LivePlaylistKind, name: String, url: String, user: String, password: String, onSaved: () -> Unit) {
        if (_uiState.value.checking) return
        val force = _uiState.value.canForce
        saveJob = viewModelScope.launch {
            _uiState.update { it.copy(checking = true, formError = null) }
            val playlist = build(kind, name, url, user, password)
            val error = when {
                playlist == null -> R.string.live_list_error_fields
                else -> (repository.load(playlist) as? PlaylistResult.Failed)?.error?.message()
            }
            if (playlist != null && (error == null || force)) {
                repository.add(playlist)
                _uiState.update { it.copy(checking = false, formError = null, canForce = false) }
                onSaved()
            } else {
                _uiState.update { it.copy(checking = false, formError = error, canForce = playlist != null) }
            }
        }
    }

    private suspend fun build(kind: LivePlaylistKind, name: String, url: String, user: String, password: String): LivePlaylist? {
        val address = if (kind == LivePlaylistKind.M3U) normalizePlaylistUrl(url) else normalizeXtreamServer(url)
        if (address == null || (kind == LivePlaylistKind.XTREAM && (user.isBlank() || password.isBlank()))) return null
        val title = name.trim().take(40).ifEmpty {
            val count = repository.playlists.first().size + 1
            context.getString(R.string.live_list_default_name) + if (count > 1) " $count" else ""
        }
        val account = kind == LivePlaylistKind.XTREAM
        return LivePlaylist(
            UUID.randomUUID().toString().take(8), title, kind, address, if (account) user.trim() else "", if (account) password.trim() else ""
        )
    }

    fun startPhone() {
        val ip = DeviceIpAddress.get(context)
        if (ip == null) {
            _uiState.update { it.copy(qrError = R.string.error_network_required) }
            return
        }
        server?.stop()
        val started = LivePlaylistConfigServer.start(context, ::submitFromPhone)
        server = started
        if (started == null) {
            _uiState.update { it.copy(qrError = R.string.error_server_ports_unavailable) }
            return
        }
        val url = "http://$ip:${started.listeningPort}/${started.key}"
        _uiState.update { it.copy(qrUrl = url, qrBitmap = QrCodeGenerator.generate(url, 512), qrError = null) }
    }

    /** Roda na thread do servidor: o celular espera a resposta. */
    private fun submitFromPhone(values: Map<String, String>): String? = runBlocking {
        val kind = if (values["kind"] == "xtream") LivePlaylistKind.XTREAM else LivePlaylistKind.M3U
        val playlist = build(kind, values["name"].orEmpty(), values["url"].orEmpty(), values["user"].orEmpty(), values["password"].orEmpty())
            ?: return@runBlocking context.getString(R.string.live_list_error_fields)
        val failed = repository.load(playlist) as? PlaylistResult.Failed
        if (failed != null) return@runBlocking context.getString(failed.error.message())
        repository.add(playlist)
        viewModelScope.launch {
            delay(1_500)
            stopPhone()
        }
        null
    }

    fun stopPhone() {
        server?.stop()
        server = null
        _uiState.update { it.copy(qrUrl = null, qrBitmap = null) }
    }

    override fun onCleared() {
        server?.stop()
    }
}
