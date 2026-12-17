package com.nuvio.tv.ui.screens.home

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.domain.model.WatchProgress
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Kalyflix: tirar uma serie do Continuar assistindo nao a esconde para sempre.
 * Quando sai um episodio novo depois da remocao, a serie volta sozinha.
 * Para remocoes antigas (sem horario salvo) vale a data do ultimo episodio visto.
 */
private const val KFX_DISMISS_PREFS = "kalyflix_cw_removidos"
private const val KFX_REVIVE_CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
private val kfxReviveLastCheck = ConcurrentHashMap<String, Long>()

private fun HomeViewModel.kfxDismissPrefs() =
    appContext.getSharedPreferences(KFX_DISMISS_PREFS, Context.MODE_PRIVATE)

private fun HomeViewModel.kfxDismissPrefKey(contentId: String) =
    "p${profileManager.activeProfileId.value}:${contentId.trim().substringBefore("|")}"

internal fun HomeViewModel.kfxRecordDismissTime(dismissKey: String) {
    if (dismissKey.isBlank()) return
    runCatching {
        kfxDismissPrefs().edit().putLong(kfxDismissPrefKey(dismissKey), System.currentTimeMillis()).apply()
    }
}

internal fun HomeViewModel.kfxReviveDismissedWithNewEpisodes(
    seeds: List<WatchProgress>,
    dismissed: Set<String>
) {
    if (dismissed.isEmpty()) return
    val profileId = profileManager.activeProfileId.value
    val nowMs = System.currentTimeMillis()
    val candidates = seeds
        .filter { it.contentId.trim() in dismissed }
        .filter { it.season != null && it.episode != null && it.season != 0 }
        .filter { it.contentType.equals("series", true) || it.contentType.equals("tv", true) }
        .groupBy { it.contentId.trim() }
        .mapNotNull { (_, items) -> items.maxWithOrNull(compareBy({ it.season }, { it.episode })) }
        .filter { seed ->
            val key = "p$profileId:${seed.contentId.trim()}"
            val last = kfxReviveLastCheck[key]
            if (last != null && nowMs - last < KFX_REVIVE_CHECK_INTERVAL_MS) return@filter false
            kfxReviveLastCheck[key] = nowMs
            true
        }
    if (candidates.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
        for (seed in candidates) {
            if (profileManager.activeProfileId.value != profileId) return@launch
            val contentId = seed.contentId.trim()
            val prefKey = "p$profileId:$contentId"
            val dismissedAt = runCatching { kfxDismissPrefs().getLong(prefKey, 0L) }.getOrDefault(0L)
            val reference = if (dismissedAt > 0L) dismissedAt else seed.lastWatched
            val meta = runCatching { kfxResolveMeta(seed) }.getOrNull() ?: continue
            val seedSeason = seed.season ?: continue
            val seedEpisode = seed.episode ?: continue
            val now = System.currentTimeMillis()
            val newEpisode = meta.videos.firstOrNull { v ->
                val s = v.season ?: return@firstOrNull false
                val e = v.episode ?: return@firstOrNull false
                if (s == 0) return@firstOrNull false
                val after = s > seedSeason || (s == seedSeason && e > seedEpisode)
                val releasedMs = kfxReleaseMs(v.released) ?: return@firstOrNull false
                after && releasedMs in (reference + 1)..now
            } ?: continue
            android.util.Log.d(
                "KfxNextUp",
                "revive-dismissed contentId=$contentId name=${seed.name} " +
                    "new=${newEpisode.season}x${newEpisode.episode} ref=$reference"
            )
            runCatching { kfxDismissPrefs().edit().remove(prefKey).apply() }
            runCatching { traktSettingsDataStore.removeDismissedNextUpKeysForContent(contentId, profileId) }
        }
    }
}
