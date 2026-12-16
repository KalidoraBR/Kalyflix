package com.nuvio.tv.ui.screens.player.aitranslate

import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.text.TextOutput

/** Kalyflix: troca o texto de cada fala pela traducao da IA (ver SubtitleAiTranslator). */
internal fun aiTranslateCues(cues: List<Cue>): List<Cue> {
    if (!SubtitleAiTranslator.enabled || cues.isEmpty()) return cues
    var changed = false
    val out = cues.map { cue ->
        val text = cue.text?.toString() ?: return@map cue
        val t = SubtitleAiTranslator.translated(text) ?: return@map cue
        changed = true
        cue.buildUpon().setText(t).build()
    }
    return if (changed) out else cues
}

/**
 * Legenda embutida: as falas so sao conhecidas quando aparecem. A fala sai no
 * original e, quando a traducao chega, e mostrada de novo ja traduzida.
 */
internal class AiTranslatingTextOutput(private val delegate: TextOutput) : TextOutput {
    private var last: CueGroup? = null
    private val listener: () -> Unit = {
        last?.let { g -> delegate.onCues(CueGroup(aiTranslateCues(g.cues), g.presentationTimeUs)) }
    }

    init { SubtitleAiTranslator.addListener(listener) }

    override fun onCues(cueGroup: CueGroup) {
        last = cueGroup
        delegate.onCues(CueGroup(aiTranslateCues(cueGroup.cues), cueGroup.presentationTimeUs))
    }

    @Suppress("DEPRECATION")
    @Deprecated("Uses the deprecated Media3 callback for text outputs.")
    override fun onCues(cues: List<Cue>) {
        delegate.onCues(aiTranslateCues(cues))
    }
}
