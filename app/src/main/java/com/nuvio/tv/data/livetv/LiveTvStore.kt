package com.nuvio.tv.data.livetv

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.domain.model.LiveChannel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/** KALYFLIX: canais favoritos e a ultima categoria aberta, por perfil. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LiveTvStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val favoritesKey = stringPreferencesKey("favorites")
    private val categoryKey = stringPreferencesKey("last_category")
    private val timelineKey = booleanPreferencesKey("timeline")
    private val sourceKey = stringPreferencesKey("source_filter")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(LiveChannel.serializer())

    private fun store() = factory.get(profileManager.activeProfileId.value, FEATURE)

    val favorites: Flow<List<LiveChannel>> = profileManager.activeProfileId
        .flatMapLatest { factory.get(it, FEATURE).data }
        .map(::read)
        .distinctUntilChanged()

    suspend fun lastCategory(): String? = store().data.first()[categoryKey]

    suspend fun setLastCategory(key: String) {
        store().edit { it[categoryKey] = key }
    }

    /** Grade de horarios em vez de cartoes. */
    suspend fun timeline(): Boolean = store().data.first()[timelineKey] ?: false

    suspend fun setTimeline(on: Boolean) {
        store().edit { it[timelineKey] = on }
    }

    /** O add-on escolhido no filtro; null mostra todos. */
    suspend fun sourceFilter(): String? = store().data.first()[sourceKey]

    suspend fun setSourceFilter(baseUrl: String?) {
        store().edit { if (baseUrl == null) it.remove(sourceKey) else it[sourceKey] = baseUrl }
    }

    /** true quando o canal passou a ser favorito. */
    suspend fun toggleFavorite(channel: LiveChannel): Boolean {
        var added = false
        store().edit { prefs ->
            val current = read(prefs)
            added = current.none { it.key == channel.key }
            val updated = if (added) current + channel else current.filterNot { it.key == channel.key }
            prefs[favoritesKey] = json.encodeToString(serializer, updated)
        }
        return added
    }

    private fun read(prefs: Preferences): List<LiveChannel> =
        prefs[favoritesKey]?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    private companion object {
        const val FEATURE = "live_tv"
    }
}
