package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** O link do Banco de Minutagens: do aparelho, igual para todos os perfis e nunca sincronizado. */
@Singleton
class TimingBankSettingsDataStore internal constructor(private val store: DataStore<Preferences>) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
        ) { context.preferencesDataStoreFile(FILE_NAME) }
    )

    val url: Flow<String> = store.data.map { it[urlKey].orEmpty() }

    suspend fun setUrl(url: String) {
        store.edit { if (url.isEmpty()) it.remove(urlKey) else it[urlKey] = url }
    }

    internal companion object {
        const val FILE_NAME = "timing_bank_settings"
        private val urlKey = stringPreferencesKey("timing_bank_url")
    }
}
