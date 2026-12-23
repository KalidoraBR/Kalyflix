package com.nuvio.tv.ui.screens.player

import androidx.media3.exoplayer.SeekParameters
import com.nuvio.tv.data.repository.SkipInterval
import com.nuvio.tv.data.repository.segmentCategory
import com.nuvio.tv.data.timingbank.EpisodeKey
import com.nuvio.tv.data.timingbank.TimingBankUiState
import com.nuvio.tv.data.timingbank.TimingEpisode
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Uma cena depois do encerramento tem de ter pelo menos isto para segurar o proximo episodio. */
private const val MIN_POST_ENDING_SCENE_SEC = 20.0
private const val TIMING_BANK_SCENE_PROVIDER = "timingbank"

internal val PlayerRuntimeController.canMarkTimings: Boolean
    get() = !_uiState.value.isLive && !contentType.equals("cloud", ignoreCase = true) &&
        currentSeason != null && (currentEpisode ?: 0) > 0

/** As marcas passam a ser do episodio que esta tocando; o TMDB e o nome podem chegar depois. */
internal fun PlayerRuntimeController.openTimingBankEpisode() {
    if (!canMarkTimings) return
    val season = currentSeason ?: return
    val episode = currentEpisode ?: return
    val id = contentId?.takeIf { it.isNotBlank() } ?: return
    val type = contentType ?: "series"
    scope.launch {
        val base = id.substringBefore(':')
        val directTmdb = id.takeIf { base.equals("tmdb", ignoreCase = true) }?.split(':')?.getOrNull(1)?.toIntOrNull()
        val imdb = base.takeIf { it.startsWith("tt") }
            ?: metaRepository.getCachedMeta(type, id)?.imdbId?.takeIf { it.startsWith("tt") }
            ?: directTmdb?.let { runCatching { tmdbService.tmdbToImdb(it, "tv") }.getOrNull() }
        if (currentSeason != season || currentEpisode != episode) return@launch
        val opened = TimingEpisode(
            key = EpisodeKey(imdb.orEmpty(), season, episode),
            seriesName = _uiState.value.contentName ?: _uiState.value.title,
            tmdbId = directTmdb,
            // Com catalogo do TMDB a numeracao ja e a dele; com os outros, so o catalogo e conhecido.
            tmdbSeason = season.takeIf { directTmdb != null },
            tmdbEpisode = episode.takeIf { directTmdb != null }
        )
        timingBank.open(opened)
        if (directTmdb != null || imdb == null) return@launch
        val tmdb = runCatching { tmdbService.imdbToTmdb(imdb, "tv") }.getOrNull() ?: return@launch
        if (currentSeason == season && currentEpisode == episode) timingBank.open(opened.copy(tmdbId = tmdb))
    }
}

internal fun PlayerRuntimeController.observeTimingBank() {
    scope.launch {
        timingBank.uiState.map { it.episode to it.bankIntervals }.distinctUntilChanged().collect {
            if (skipIntroEnabled) recomputeMergedSkipIntervals()
        }
    }
}

private fun PlayerRuntimeController.currentTimingBankState(): TimingBankUiState? =
    timingBank.uiState.value.takeIf {
        canMarkTimings && it.episode?.season == currentSeason && it.episode?.episode == currentEpisode
    }

internal fun PlayerRuntimeController.currentBankIntervals(): List<SkipInterval> =
    currentTimingBankState()?.bankIntervals.orEmpty()

/** O banco foi conferido por gente: vale mais que capitulos e servicos, trecho por trecho. */
internal fun mergeBankIntervals(bank: List<SkipInterval>, others: List<SkipInterval>): List<SkipInterval> {
    if (bank.isEmpty()) return others
    val covered = bank.mapNotNull { segmentCategory(it.type) }.toSet()
    return bank + others.filter { segmentCategory(it.type) !in covered }
}

/** Os trechos para decidir o proximo episodio, com a cena que sobra depois do encerramento marcado. */
internal fun PlayerRuntimeController.nextEpisodeSkipIntervals(durationMs: Long): List<SkipInterval> {
    val state = currentTimingBankState() ?: return skipIntervals
    val marked = state.marks.ending.takeIf { !it.absent && it.end != null }
    val ending = if (marked != null) {
        val end = marked.end!!.toDouble()
        SkipInterval(marked.start?.toDouble() ?: end, end, "ed", TIMING_BANK_SCENE_PROVIDER)
    } else {
        state.bankIntervals.firstOrNull { segmentCategory(it.type) == "ending" }
    }
    return withPostEndingScene(skipIntervals, ending, durationMs)
}

/** Sobrou video depois do encerramento conferido: e uma cena, e o proximo episodio espera por ela. */
internal fun withPostEndingScene(
    intervals: List<SkipInterval>,
    ending: SkipInterval?,
    durationMs: Long
): List<SkipInterval> {
    val durationSec = durationMs / 1000.0
    if (ending == null || durationSec - ending.endTime < MIN_POST_ENDING_SCENE_SEC) return intervals
    return listOf(ending) +
        intervals.filter { segmentCategory(it.type) != "ending" && it.type != "post-credits" } +
        SkipInterval(ending.endTime, durationSec, "post-credits", TIMING_BANK_SCENE_PROVIDER)
}

internal fun PlayerRuntimeController.showTimingPanel() {
    if (!canMarkTimings) return
    hideControlsJob?.cancel()
    openTimingBankEpisode()
    _uiState.update {
        it.copy(
            showTimingPanel = true,
            showControls = true,
            showPauseOverlay = false,
            showAudioOverlay = false,
            showSubtitleOverlay = false,
            showSubtitleStylePanel = false,
            showSubtitleTimingDialog = false,
            showSpeedDialog = false,
            showMoreDialog = false
        )
    }
}

internal fun PlayerRuntimeController.dismissTimingPanel() {
    _uiState.update { it.copy(showTimingPanel = false) }
    scheduleHideControls()
}

/** Leva o video ao tempo marcado, no quadro exato, sem mexer no que esta na tela. */
internal fun PlayerRuntimeController.seekToMarkedTime(seconds: Int) {
    if (_playbackTimeline.value.isLive) return
    val target = seconds * 1000L
    pendingPreviewSeekPosition = null
    seekPlaybackTo(target, SeekParameters.EXACT, exact = true)
    updatePlaybackTimeline(currentPosition = target)
    scheduleProgressSyncAfterSeek()
}
