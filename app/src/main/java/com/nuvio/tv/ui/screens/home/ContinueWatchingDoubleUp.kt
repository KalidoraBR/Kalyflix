package com.nuvio.tv.ui.screens.home

/** Dois toques rapidos para cima num cartao do Continuar assistindo abrem a pagina do titulo (como no Legacy). */
internal class ContinueWatchingDoubleUp(private val windowMs: Long = 450L) {
    private var armed: Pair<ContinueWatchingItem, Int>? = null
    private var armedAtMs = 0L

    /** Devolve o cartao a abrir, com a posicao dele, ou null para a tecla seguir o caminho normal. */
    fun onKeyDown(
        isUp: Boolean,
        repeated: Boolean,
        atMs: Long,
        focused: Pair<ContinueWatchingItem, Int>?
    ): Pair<ContinueWatchingItem, Int>? {
        // Segurar a tecla rola a tela: nao conta como toque.
        if (repeated || !isUp) {
            armed = null
            return null
        }
        val first = armed
        armed = null
        if (first != null && atMs - armedAtMs <= windowMs) return first
        armed = focused
        armedAtMs = atMs
        return null
    }
}
