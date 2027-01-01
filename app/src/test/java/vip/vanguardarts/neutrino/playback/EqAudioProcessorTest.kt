package vip.vanguardarts.neutrino.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class EqAudioProcessorTest {
    /** A 1 kHz tone on the left, silence on the right. */
    private val tone = ShortArray(44100 * 2) { i ->
        if (i % 2 == 0) (4000 * sin(2 * PI * 1000 * (i / 2) / 44100)).toInt().toShort() else 0
    }

    private fun run(gains: List<Float>?): ShortArray {
        val eq = EqAudioProcessor()
        eq.gains = gains
        eq.configure(AudioFormat(44100, 2, C.ENCODING_PCM_16BIT))
        eq.flush()
        val input = ByteBuffer.allocateDirect(tone.size * 2).order(ByteOrder.nativeOrder())
        tone.forEach(input::putShort)
        input.flip()
        eq.queueInput(input)
        val out = eq.output
        return ShortArray(out.remaining() / 2) { out.short }
    }

    private fun peak(s: ShortArray, channel: Int) =
        (s.size / 2 until s.size).filter { it % 2 == channel }.maxOf { abs(s[it].toInt()) }

    @Test fun isSilentlyPassedWhenOffOrFlat() {
        assertArrayEquals(tone, run(null))
        assertArrayEquals(tone, run(List(10) { 0f }))
    }

    @Test fun shapesEachChannelByItself() {
        val out = run(List(10) { if (it == 5) 6f else 0f })
        assertEquals(tone.size, out.size)
        assertEquals(4000 * 1.995, peak(out, 0).toDouble(), 60.0)
        assertEquals(0, peak(out, 1))
    }

    @Test fun clipsInsteadOfWrappingRound() {
        val out = run(List(10) { if (it == 5) 24f else 0f })
        assertEquals(32768.0, peak(out, 0).toDouble(), 1.0)
    }
}
