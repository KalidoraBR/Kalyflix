package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import java.time.ZoneId

/**
 * KALYFLIX: a vez de cada lancamento no Continuar assistindo. Um episodio novo fica em 1o ate a
 * pessoa ver a tela inicial com ele; a partir dai ele vale pela hora em que foi visto ali, e o que
 * ela assistir depois passa na frente. A hora fica guardada, para ele nao voltar ao topo sozinho.
 */
internal object KfxReleaseOrder {
    private const val PREFS = "kalyflix_lancamentos"
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val ALERT_WINDOW_MS = 60 * DAY_MS
    private const val KEEP_MS = 90 * DAY_MS
    /** Na primeira vez, so o que saiu ha pouco sobe; o resto fica onde ja estava. */
    private const val FIRST_RUN_MS = 3 * DAY_MS
    private const val SINCE = "since|"
    const val TOP = Long.MAX_VALUE

    private var prefs: SharedPreferences? = null
    private var profile: () -> Int = { 0 }

    fun init(context: Context, activeProfile: () -> Int) {
        use(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE), activeProfile)
    }

    internal fun use(store: SharedPreferences?, activeProfile: () -> Int) {
        prefs = store
        profile = activeProfile
    }

    /** Quando saiu. Data sem hora vale a partir da meia-noite daqui, nao da de Londres. */
    fun releasedAt(info: NextUpInfo, zone: ZoneId = ZoneId.systemDefault()): Long? =
        info.released?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
            ?: info.releaseTimestamp

    /** Lugar do lancamento na fileira, em horario. null = nao e lancamento, segue a regra de sempre. */
    fun position(info: NextUpInfo, now: Long = System.currentTimeMillis()): Long? {
        val store = prefs ?: return null
        if (info.isPremiere || !info.hasAired) return null
        val released = releasedAt(info) ?: return null
        if (released <= info.lastWatched || now - released > ALERT_WINDOW_MS) return null
        if (released > now) return info.lastWatched
        val seenAt = store.getLong(key(info), 0L)
        if (seenAt > 0L) return seenAt
        val since = store.getLong(SINCE + profile(), 0L).takeIf { it > 0L } ?: now
        return if (released < since - FIRST_RUN_MS) released else TOP
    }

    /** A tela inicial esta a vista com estes cartoes. */
    fun confirmSeen(items: List<ContinueWatchingItem>, now: Long = System.currentTimeMillis()) {
        val store = prefs ?: return
        val sinceKey = SINCE + profile()
        val firstRun = !store.contains(sinceKey)
        val fresh = items.filterIsInstance<ContinueWatchingItem.NextUp>().filter { position(it.info, now) == TOP }
        if (!firstRun && fresh.isEmpty()) return
        val edit = store.edit()
        if (firstRun) edit.putLong(sinceKey, now)
        if (fresh.isNotEmpty()) {
            val lastWatched = items.maxOf {
                when (it) {
                    is ContinueWatchingItem.InProgress -> it.progress.lastWatched
                    is ContinueWatchingItem.NextUp -> it.info.lastWatched
                }
            }
            val own = "${profile()}|"
            val stamps = store.all.filterKeys { !it.startsWith(SINCE) }
            // Sem nada assistido desde os ultimos lancamentos, os novos entram junto com eles, e ai
            // quem decide e a data: o mais novo na frente.
            val stamp = stamps.filterKeys { it.startsWith(own) }.values.mapNotNull { it as? Long }.maxOrNull()
                ?.takeIf { it > lastWatched } ?: maxOf(now, lastWatched + 1)
            fresh.forEach { edit.putLong(key(it.info), stamp) }
            stamps.forEach { (name, value) -> if (now - ((value as? Long) ?: 0L) > KEEP_MS) edit.remove(name) }
        }
        edit.apply()
    }

    private fun key(info: NextUpInfo) = "${profile()}|${info.contentId}|${info.season}|${info.episode}"
}
