package com.nuvio.tv.ui.screens.player

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogueBoostAudioSinkTest {
    private val inner = mockk<AudioSink>(relaxed = true) {
        every { getFormatSupport(any()) } returns AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
    }
    private val sink = PlaybackSpeedAwareAudioSink(inner)
    private val dolby = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3).build()
    private val pcm = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).build()

    @Test
    fun `dolby goes direct until the boost is on`() {
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(dolby))
        sink.setDialogueBoostForcePcm(true)
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, sink.getFormatSupport(dolby))
        assertTrue(sink.shouldForcePcmForFormat(dolby))
        assertFalse(sink.shouldForcePcmForFormat(pcm))
        sink.setDialogueBoostForcePcm(false)
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, sink.getFormatSupport(dolby))
    }

    @Test
    fun `tells when the sound bypasses the app`() {
        val seen = mutableListOf<Boolean>()
        sink.onDirectAudioChanged = { seen += it }
        sink.configure(dolby, 0, null)
        sink.configure(pcm, 0, null)
        assertEquals(listOf(true, false), seen)
    }
}
