@file:OptIn(UnstableApi::class)

package vip.vanguardarts.neutrino.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import vip.vanguardarts.neutrino.core.Eq
import vip.vanguardarts.neutrino.core.EqFilter

/** Runs the equalizer over the sound. Changes are heard at once. */
class EqAudioProcessor : BaseAudioProcessor() {
    /** The gains to apply, or `null` when the equalizer is off. */
    @Volatile
    var gains: List<Float>? = null

    private var filter: EqFilter? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: StreamMetadata) {
        filter = EqFilter(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
    }

    override fun onReset() {
        filter = null
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val eq = filter
        eq?.setGains(gains ?: Eq.FLAT)
        if (eq == null || eq.isFlat) {
            out.put(inputBuffer)
        } else {
            val channels = inputAudioFormat.channelCount
            var channel = 0
            while (inputBuffer.hasRemaining()) {
                val y = eq.process(inputBuffer.short / 32768.0, channel)
                out.putShort((y * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                if (++channel == channels) channel = 0
            }
        }
        out.flip()
    }
}
