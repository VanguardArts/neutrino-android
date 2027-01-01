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
import vip.vanguardarts.neutrino.core.GainMode
import vip.vanguardarts.neutrino.core.GainTags
import vip.vanguardarts.neutrino.core.gainFactor

/** Evens out the loudness and runs the equalizer over the sound. Changes are heard at once. */
class EqAudioProcessor : BaseAudioProcessor() {
    /** The gains to apply, or `null` when the equalizer is off. */
    @Volatile
    var gains: List<Float>? = null

    /** How to use the loudness tags: the mode and the pre-amp in decibels. */
    @Volatile
    var replayGain: Pair<GainMode, Float> = GainMode.OFF to 0f

    /** The loudness tags of what comes next. They take effect where that track starts. */
    @Volatile
    var nextTags = GainTags()

    private var tags = GainTags()
    private var filter: EqFilter? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush(streamMetadata: StreamMetadata) {
        tags = nextTags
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
        val (mode, preamp) = replayGain
        val gain = gainFactor(mode, tags, preamp).toDouble()
        if (eq == null || (eq.isFlat && gain == 1.0)) {
            out.put(inputBuffer)
        } else {
            val channels = inputAudioFormat.channelCount
            var channel = 0
            while (inputBuffer.hasRemaining()) {
                val y = eq.process(inputBuffer.short / 32768.0 * gain, channel)
                out.putShort((y * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                if (++channel == channels) channel = 0
            }
        }
        out.flip()
    }
}
