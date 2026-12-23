package com.nuvio.tv.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.data.local.TimingBankSettingsDataStore
import com.nuvio.tv.data.timingbank.TimingBankProtocol
import com.nuvio.tv.data.timingbank.TimingBankRepository
import com.nuvio.tv.data.timingbank.TimingBankUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TimingBankSettingsViewModel @Inject constructor(
    private val settings: TimingBankSettingsDataStore,
    private val repository: TimingBankRepository
) : ViewModel() {
    val url: StateFlow<String> = settings.url.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val bank: StateFlow<TimingBankUiState> = repository.uiState

    /** false = nao e um link http(s); nada muda. */
    fun saveUrl(input: String): Boolean {
        val url = TimingBankProtocol.normalizeUrl(input) ?: return false
        viewModelScope.launch { settings.setUrl(url) }
        return true
    }

    fun refresh() = repository.refresh()
}
